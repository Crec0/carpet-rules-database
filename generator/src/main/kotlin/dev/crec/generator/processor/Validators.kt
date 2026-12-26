package dev.crec.generator.processor

import java.lang.classfile.AnnotationValue
import java.lang.classfile.ClassFile
import java.lang.classfile.Instruction
import java.lang.classfile.Opcode
import java.lang.classfile.instruction.ConstantInstruction
import java.lang.classfile.instruction.FieldInstruction
import java.lang.classfile.instruction.InvokeInstruction
import java.util.zip.ZipFile

/** Read validator text without loading classes or running arbitrary mod code. */
internal class Validators(
    private val zip: ZipFile,
    private val lang: Map<String, String>,
    private val external: Map<String, String> = emptyMap(),
) {
    private val cache = mutableMapOf<String, String>()

    fun describe(value: AnnotationValue): List<String> =
        when (value) {
            is AnnotationValue.OfArray -> {
                value.values().flatMap(::describe)
            }

            is AnnotationValue.OfClass -> {
                val path =
                    value
                        .classSymbol()
                        .descriptorString()
                        .removePrefix("L")
                        .removeSuffix(";")
                listOf(cache.getOrPut(path) { lookup(path) ?: value.classSymbol().displayName() })
            }

            else -> {
                emptyList()
            }
        }

    // Follow the method reference used as a builder's validation message supplier.
    fun supplier(handle: java.lang.constant.DirectMethodHandleDesc): String? {
        val path =
            handle
                .owner()
                .descriptorString()
                .removePrefix("L")
                .removeSuffix(";")
        return feedback(path, handle.methodName(), handle.lookupDescriptor(), emptyList(), 0)
    }

    private fun feedback(
        path: String,
        name: String,
        type: String,
        args: List<Any>,
        depth: Int,
    ): String? {
        if (depth > 3) return null
        val entry = zip.getEntry("$path.class") ?: return null
        val model = ClassFile.of().parse(zip.getInputStream(entry).use { it.readBytes() })
        val method =
            model.methods().singleOrNull {
                it.methodName().equalsString(name) && it.methodType().equalsString(type)
            } ?: return null
        val body = method.code().orElse(null) ?: return null
        val code = body.filterIsInstance<Instruction>()
        val constants: List<Any> =
            code.filterIsInstance<ConstantInstruction>().mapNotNull {
                it
                    .constantValue()
            }
        val keys = constants.filterIsInstance<String>().toMutableList()
        for (field in code.filterIsInstance<FieldInstruction>()) {
            if (field.opcode() == Opcode.GETSTATIC) {
                keys.add(field.name().stringValue().lowercase())
            }
        }
        val translations = keys.mapNotNull { translate(it, args) }.distinct()
        if (translations.size == 1) {
            return translations.single()
        }
        if (code.size == 2 && code.last().opcode() == Opcode.ARETURN) {
            return constants.singleOrNull() as? String
        }
        val call =
            code.filterIsInstance<InvokeInstruction>().singleOrNull { it.opcode() == Opcode.INVOKESTATIC }
                ?: return null
        if (constants.size != call.typeSymbol().parameterCount()) return null
        return feedback(
            call.owner().asInternalName(),
            call.name().stringValue(),
            call.type().stringValue(),
            constants,
            depth + 1,
        )
    }

    fun lookup(path: String): String? {
        var current = path
        val visited = mutableSetOf<String>()
        var message: String? = null
        var arguments = emptyList<Any>()
        while (visited.add(current)) {
            val entry = zip.getEntry("$current.class") ?: return message ?: external[current]
            val model = ClassFile.of().parse(zip.getInputStream(entry).use { it.readBytes() })
            for (method in model.methods()) {
                val name = method.methodName().stringValue()
                if (name !in setOf("description", "errorMessage", "<init>")) continue
                val code = method.code().orElse(null)?.filterIsInstance<Instruction>() ?: continue
                val constants: List<Any> =
                    code.filterIsInstance<ConstantInstruction>().mapNotNull { it.constantValue() }
                if (name == "<init>") {
                    val parent = model.superclass().orElse(null)?.asInternalName()
                    val call =
                        code.filterIsInstance<InvokeInstruction>().firstOrNull {
                            it.name().equalsString("<init>") && it.owner().asInternalName() == parent
                        }
                    if (
                        arguments.isEmpty() &&
                        call != null &&
                        call.typeSymbol().parameterCount() == constants.size
                    ) {
                        arguments = constants
                    }
                    continue
                }
                val literals = constants.filterIsInstance<String>()
                val direct = code.size == 2 && code.last().opcode() == Opcode.ARETURN
                if (
                    direct &&
                    name == "description" &&
                    method.methodType().equalsString("()Ljava/lang/String;")
                ) {
                    val text = literals.singleOrNull()?.takeIf { it.isNotBlank() }
                    if (text != null) {
                        return translate(text, arguments) ?: text
                    }
                }
                val resolved = literals.mapNotNull { translate(it, arguments) }.distinct().singleOrNull()
                if (name == "description" && resolved != null) {
                    return resolved
                }
                if (message == null) {
                    val literal = if (direct) literals.singleOrNull() else null
                    message = resolved ?: literal
                }
            }
            current = model.superclass().orElse(null)?.asInternalName() ?: break
        }
        return message
    }

    private fun translate(
        key: String,
        arguments: List<Any>,
    ): String? {
        val template =
            lang[key] ?: lang.filterKeys { it.endsWith(".$key") }.values.singleOrNull() ?: return null
        return interpolate(template, arguments)
    }
}

internal fun interpolate(
    template: String,
    arguments: List<Any>,
): String? {
    var sequential = 0
    var missing = false
    val result =
        Regex("""%(?:(\d+)\$)?[sdf]""").replace(template) { match ->
            val index = match.groupValues[1].toIntOrNull()?.minus(1) ?: sequential++
            arguments.getOrNull(index)?.toString() ?: "".also { missing = true }
        }
    return result.takeUnless { missing }
}
