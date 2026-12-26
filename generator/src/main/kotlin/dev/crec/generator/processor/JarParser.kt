package dev.crec.generator.processor

import dev.crec.generator.config.CarpetExtension
import java.io.File
import java.lang.classfile.AnnotationValue
import java.lang.classfile.Attributes
import java.lang.classfile.ClassFile
import java.lang.classfile.ClassModel
import java.lang.classfile.CodeModel
import java.lang.classfile.Instruction
import java.lang.classfile.Opcode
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

data class Parsed(
    val version: String?,
    val rules: List<Rule>,
)

internal fun defaultOptions(type: String): List<String> =
    if (type == "boolean") listOf("true", "false") else emptyList()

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
    ).associate { it.javaObjectType.simpleName to requireNotNull(it.javaPrimitiveType) }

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
        "long",
        -> "0"

        "float",
        "double",
        -> "0.0"

        "char" -> "\u0000"

        else -> null
    }

internal fun ClassModel.enumOptions(): List<String> =
    fields()
        .filter { it.flags().flagsMask() and ClassFile.ACC_ENUM != 0 }
        .map { it.fieldName().stringValue().lowercase() }

internal class EnumOptions(
    private val zip: ZipFile,
    private val external: Map<String, List<String>>,
) {
    private val cache = mutableMapOf<ClassDesc, List<String>>()

    operator fun get(type: ClassDesc): List<String> =
        cache.getOrPut(type) {
            if (!type.isClassOrInterface || type.packageName() == "java.lang") {
                return@getOrPut emptyList()
            }
            val path = type.descriptorString().removePrefix("L").removeSuffix(";")
            val entry = zip.getEntry("$path.class") ?: return@getOrPut external[path].orEmpty()
            val model = ClassFile.of().parse(zip.getInputStream(entry).use { it.readBytes() })
            model.enumOptions()
        }
}

internal fun fieldLiteral(
    type: String,
    literal: String?,
    choices: List<String> = emptyList(),
): String? =
    when {
        choices.isNotEmpty() -> literal?.lowercase()?.takeIf { it in choices }
        type == "boolean" -> booleanLiteral(literal)
        type == "char" -> literal?.toIntOrNull()?.toChar()?.toString()
        else -> literal
    }

internal fun InvokeInstruction.boxes(
    fieldType: String = typeSymbol().returnType().descriptorString(),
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
        "FALSE",
        -> "false"

        "1",
        "TRUE",
        -> "true"

        else -> null
    }

internal fun ClassModel.staticInitializer(): CodeModel? {
    val method = methods().firstOrNull { it.methodName().equalsString("<clinit>") }
    return method?.code()?.orElse(null)
}

private fun assignedLiteral(instruction: Instruction?): String? {
    if (instruction is ConstantInstruction) {
        return instruction.constantValue()?.toString()
    }
    if (instruction !is FieldInstruction || instruction.opcode() != Opcode.GETSTATIC) return null

    // Enum constants are static fields whose declared type is the enclosing enum.
    val ownerType = "L" + instruction.owner().asInternalName() + ";"
    if (instruction.type().stringValue() != ownerType) return null
    return instruction.name().stringValue()
}

// Read only direct assignments. Never load mod classes or invoke their initializers.
private fun defaults(model: ClassModel): Map<String, String?> {
    val code = model.staticInitializer() ?: return emptyMap()
    val owner = model.thisClass().asInternalName()
    val values = mutableMapOf<String, String?>()
    var beforePrevious: Instruction? = null
    var previous: Instruction? = null
    for (instruction in code) {
        if (instruction !is Instruction) continue
        if (
            instruction is FieldInstruction &&
            instruction.opcode() == Opcode.PUTSTATIC &&
            instruction.owner().asInternalName() == owner
        ) {
            val boxed = previous is InvokeInstruction && previous.boxes(instruction.type().stringValue())
            val literal = if (boxed) beforePrevious else previous
            values[instruction.name().stringValue()] = assignedLiteral(literal)
        }
        beforePrevious = previous
        previous = instruction
    }
    return values
}

private fun CarpetExtension.usesFactory(path: String): Boolean {
    if (parser != "rulefactory") return false
    val className = path.substringAfterLast('/')
    return settingsFiles.isEmpty() || settingsFiles.any { it.substringAfterLast('/') == className }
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
            if (!entry.name.endsWith(".class") || !project.isSettings(path)) continue
            val model = ClassFile.of().parse(zip.getInputStream(entry).use { it.readBytes() })
            if (project.usesFactory(path)) {
                rules += factoryRules(model, lang, validators, project.rulesRoot, enums)
            }
            val values = defaults(model)
            for (field in model.fields()) {
                val annotations =
                    field.findAttribute(Attributes.runtimeVisibleAnnotations()).orElse(null)?.annotations()
                        ?: continue

                val ann =
                    project.ruleAnnotation(annotations) {
                        it.classSymbol().displayName().substringAfterLast('$')
                    } ?: continue
                val attrs = ann.elements().associate { it.name().stringValue() to it.value().strings() }

                fun attr(key: String) = attrs[key].orEmpty()
                val id = field.fieldName().stringValue()
                val name = attr("name").firstOrNull()?.ifBlank { id } ?: id
                val root = lang.ruleRoot(project.rulesRoot, name)
                // Keep existing scalar notes in extras so their share IDs remain stable.
                val extras =
                    lang.numbered("$root.extra") +
                        listOfNotNull(lang["$root.additional"], lang["$root.extra"])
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
                val validation = mutableListOf<String>()
                for (element in ann.elements()) {
                    val key = element.name().stringValue()
                    if (key == "validate" || key == "validators") {
                        validation += validators.describe(element.value())
                    }
                }
                validation += lang.numbered("$root.additional")

                val rule =
                    Rule(
                        name = name,
                        description =
                            lang["$root.desc"]?.takeIf { it.isNotBlank() } ?: attr("desc").firstOrNull(),
                        type = type,
                        value = default,
                        strict = attr("strict").firstOrNull() != "false",
                        categories = attr("categories").ifEmpty { attr("category") },
                        options = attr("options").ifEmpty { defaultOptions(type) },
                        extras = extras.ifEmpty { attr("extra") },
                        validators = validation,
                        conditions = attr("conditions"),
                    )
                rules += rule.withEnumOptions(choices)
            }
        }
        Parsed(metadata?.get("version")?.toString(), zip.localize(project, rules, lang))
    }
