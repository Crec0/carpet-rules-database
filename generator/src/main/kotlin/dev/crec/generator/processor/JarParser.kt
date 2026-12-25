package dev.crec.generator.processor

import dev.crec.generator.config.CarpetExtension
import java.io.File
import java.lang.classfile.*
import java.lang.classfile.instruction.ConstantInstruction
import java.lang.classfile.instruction.FieldInstruction
import java.lang.classfile.instruction.InvokeInstruction
import java.lang.constant.ClassDesc
import java.util.zip.ZipFile

data class Rule(
    val name: String,
    val description: String?,
    val type: String,
    val value: String?,
    val strict: Boolean,
    val categories: List<String>,
    val options: List<String>,
    val extras: List<String>,
    val validators: List<String>,
    val conditions: List<String>,
    val translations: List<RuleTranslation> = emptyList(),
)

data class Parsed(val version: String?, val rules: List<Rule>)

// An enum can only accept its declared constants, even with lenient string validation.
internal fun Rule.withEnumOptions(constants: List<String>): Rule =
    if (constants.isEmpty()) this else copy(strict = true, options = constants)

private fun AnnotationValue.strings(): List<String> =
    when (this) {
        is AnnotationValue.OfArray -> values().flatMap { it.strings() }
        is AnnotationValue.OfConstant -> listOf(resolvedValue().toString())
        is AnnotationValue.OfClass -> listOf(classSymbol().displayName())
        is AnnotationValue.OfEnum -> listOf(constantName().stringValue())
        else -> emptyList()
    }

internal val boxedTypes =
    listOf(
            Boolean::class,
            Byte::class,
            Short::class,
            Int::class,
            Long::class,
            Float::class,
            Double::class,
            Char::class,
        )
        .associate { it.javaObjectType.simpleName to requireNotNull(it.javaPrimitiveType) }

// The enclosing settings class can change between releases. Keep the full JVM
// descriptor for class lookup, but use the same simple name as the source parser.
internal fun ruleType(type: String): String {
    val name = type.substringAfterLast('$')
    return boxedTypes[name.removePrefix("java.lang.")]?.name ?: name
}

// Use the declared type before normalizing wrappers. An unassigned Boolean is null.
internal fun primitiveDefault(type: String): String? =
    when (type) {
        "boolean" -> "false"
        "byte",
        "short",
        "int",
        "long" -> "0"
        "float",
        "double" -> "0.0"
        "char" -> "\u0000"
        else -> null
    }

internal fun ClassModel.enumOptions(): List<String> =
    fields()
        .filter { it.flags().flagsMask() and ClassFile.ACC_ENUM != 0 }
        .map { it.fieldName().stringValue().lowercase() }

internal class EnumOptions(private val zip: ZipFile, private val external: Map<String, List<String>>) {
    private val cache = mutableMapOf<ClassDesc, List<String>>()

    operator fun get(type: ClassDesc): List<String> =
        cache.getOrPut(type) {
            if (!type.isClassOrInterface || type.packageName() == "java.lang") return@getOrPut emptyList()
            val path = type.descriptorString().removePrefix("L").removeSuffix(";")
            val entry = zip.getEntry("$path.class") ?: return@getOrPut external[path].orEmpty()
            val model = ClassFile.of().parse(zip.getInputStream(entry).use { it.readBytes() })
            model.enumOptions()
        }
}

internal fun fieldLiteral(type: String, literal: String?, choices: List<String> = emptyList()): String? =
    when {
        choices.isNotEmpty() -> literal?.lowercase()?.takeIf { it in choices }
        type == "boolean" -> booleanLiteral(literal)
        type == "char" -> literal?.toIntOrNull()?.toChar()?.toString()
        else -> literal
    }

internal fun InvokeInstruction.boxes(
    fieldType: String = typeSymbol().returnType().descriptorString()
): Boolean {
    val owner = owner().asInternalName()
    if (!owner.startsWith("java/lang/")) return false
    val primitive = boxedTypes[owner.removePrefix("java/lang/")]?.descriptorString() ?: return false
    return opcode() == Opcode.INVOKESTATIC &&
        name().equalsString("valueOf") &&
        fieldType == "L$owner;" &&
        type().equalsString("($primitive)$fieldType")
}

internal fun booleanLiteral(value: String?) =
    when (value) {
        "0",
        "FALSE" -> "false"
        "1",
        "TRUE" -> "true"
        else -> null
    }

// Read only direct assignments. Never load mod classes or invoke their initializers.
private fun defaults(model: ClassModel): Map<String, String?> = buildMap {
    var beforePrevious: Instruction? = null
    var previous: Instruction? = null
    model
        .methods()
        .firstOrNull { it.methodName().equalsString("<clinit>") }
        ?.code()
        ?.orElse(null)
        ?.forEach { ins ->
            if (ins !is Instruction) return@forEach
            if (
                ins is FieldInstruction &&
                    ins.opcode() == Opcode.PUTSTATIC &&
                    ins.owner().asInternalName() == model.thisClass().asInternalName()
            ) {
                val type = ins.type().stringValue()
                val call = previous
                val prior = if (call is InvokeInstruction && call.boxes(type)) beforePrevious else call
                val literal =
                    when {
                        prior is ConstantInstruction -> prior.constantValue()?.toString()
                        prior is FieldInstruction &&
                            prior.opcode() == Opcode.GETSTATIC &&
                            prior.type().stringValue() == "L" + prior.owner().asInternalName() + ";" ->
                            prior.name().stringValue()

                        else -> null
                    }
                put(ins.name().stringValue(), literal)
            }
            beforePrevious = previous
            previous = ins
        }
}

fun parseJar(
    project: CarpetExtension,
    file: File,
    external: Map<String, String> = emptyMap(),
    externalEnums: Map<String, List<String>> = emptyMap(),
): Parsed =
    ZipFile(file).use { zip ->
        val lang = zip.translations(project)
        val validators = Validators(zip, lang, external)
        val enums = EnumOptions(zip, externalEnums)
        val metadata =
            zip.getEntry("fabric.mod.json")?.let {
                json.fromJson(zip.getInputStream(it).bufferedReader().use { reader -> reader.readText() })
                    as? Map<*, *>
            }
        val rules = mutableListOf<Rule>()
        for (entry in zip.entries()) {
            val path = entry.name.removeSuffix(".class")
            if (
                !entry.name.endsWith(".class") ||
                    !(path.endsWith("Settings", true) || path in project.settingsFiles)
            )
                continue
            val model = ClassFile.of().parse(zip.getInputStream(entry).use { it.readBytes() })
            if (
                project.parser == "rulefactory" &&
                    (project.settingsFiles.isEmpty() ||
                        project.settingsFiles.any {
                            it.substringAfterLast('/') == path.substringAfterLast('/')
                        })
            ) {
                rules += factoryRules(model, lang, validators, project.rulesRoot, enums)
            }
            val values = defaults(model)
            for (field in model.fields()) {
                val annotations =
                    field.findAttribute(Attributes.runtimeVisibleAnnotations()).orElse(null)?.annotations()
                        ?: continue

                fun java.lang.classfile.Annotation.simpleName() =
                    classSymbol().displayName().substringAfterLast('$')

                val ann =
                    annotations.firstOrNull { it.simpleName() in project.annotations }
                        ?: annotations.firstOrNull { it.simpleName() == "Rule" }
                        ?: annotations.firstOrNull { it.simpleName().endsWith("Rule") }
                        ?: continue
                val attrs = ann.elements().associate { it.name().stringValue() to it.value().strings() }
                fun attr(key: String) = attrs[key].orEmpty()
                val id = field.fieldName().stringValue()
                val name = attr("name").firstOrNull()?.ifBlank { id } ?: id
                val root =
                    listOfNotNull(project.rulesRoot, "carpet.rule", "rule")
                        .map { "$it.$name" }
                        .firstOrNull { "$it.desc" in lang }
                        ?: lang.keys.firstOrNull { it.endsWith(".rule.$name.desc") }?.removeSuffix(".desc")
                val extras =
                    lang.keys
                        .filter { it.startsWith("$root.extra.") }
                        .sortedBy { it.substringAfterLast('.').toIntOrNull() }
                        .map { lang.getValue(it) } +
                        listOfNotNull(
                            lang["$root.additional"],
                            lang["$root.extra"],
                        )
                val declared = field.fieldTypeSymbol()
                val type = ruleType(declared.displayName())
                val choices = enums[declared]
                val constant = field.findAttribute(Attributes.constantValue()).orElse(null)
                val default =
                    when {
                        // A recorded null means an assignment exists but could not be evaluated.
                        id in values -> fieldLiteral(type, values[id], choices)
                        constant != null -> fieldLiteral(type, constant.constant().constantValue().toString())
                        else -> primitiveDefault(declared.displayName())
                    }
                rules +=
                    Rule(
                            name,
                            lang["$root.desc"]?.takeIf { it.isNotBlank() } ?: attr("desc").firstOrNull(),
                            type,
                            default,
                            attr("strict").firstOrNull() != "false",
                            attr("categories").ifEmpty { attr("category") },
                            attr("options").ifEmpty {
                                if (type == "boolean") listOf("true", "false") else emptyList()
                            },
                            extras.ifEmpty { attr("extra") },
                            ann.elements()
                                .filter { it.name().stringValue() in setOf("validate", "validators") }
                                .flatMap { validators.describe(it.value()) },
                            attr("conditions"),
                        )
                        .withEnumOptions(choices)
            }
        }
        Parsed(metadata?.get("version")?.toString(), zip.localize(project, rules, lang))
    }
