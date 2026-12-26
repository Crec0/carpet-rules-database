package dev.crec.generator.processor

import java.lang.classfile.ClassModel
import java.lang.classfile.Instruction
import java.lang.classfile.Opcode
import java.lang.classfile.instruction.ConstantInstruction
import java.lang.classfile.instruction.FieldInstruction
import java.lang.classfile.instruction.InvokeDynamicInstruction
import java.lang.classfile.instruction.InvokeInstruction
import java.lang.constant.ClassDesc
import java.lang.constant.DirectMethodHandleDesc

// Read static builder chains such as RuleFactory.of(...).build().
internal fun factoryRules(
    model: ClassModel,
    lang: Map<String, String>,
    validators: Validators,
    root: String?,
    enums: EnumOptions,
): List<Rule> =
    buildList {
        val initializer = model.staticInitializer() ?: return@buildList
        val code = initializer.filterIsInstance<Instruction>()
        var builder: String? = null
        var supplier: DirectMethodHandleDesc? = null
        var rule: Rule? = null
        var choices = emptyList<String>()
        val arguments = mutableListOf<String>()
        for ((index, ins) in code.withIndex()) {
            if (ins is ConstantInstruction && rule != null) {
                val constant: Any? = ins.constantValue()
                if (constant is String) {
                    arguments.add(constant)
                }
            }
            if (
                ins is InvokeDynamicInstruction &&
                rule != null &&
                ins.typeSymbol().returnType().displayName() == "Supplier"
            ) {
                val handles = ins.bootstrapArgs().filterIsInstance<DirectMethodHandleDesc>()
                supplier = handles.singleOrNull()
            }
            if (ins !is InvokeInstruction) continue
            val owner = ins.owner().asInternalName()
            val method = ins.name().stringValue()
            if (
                owner.substringAfterLast('/') == "RuleFactory" &&
                method in setOf("of", "create") &&
                ins.typeSymbol().parameterCount() >= 2
            ) {
                builder =
                    ins
                        .typeSymbol()
                        .returnType()
                        .descriptorString()
                        .removePrefix("L")
                        .removeSuffix(";")
                supplier = null
                rule = null
                arguments.clear()
                // Older factories accept (Class<T>, String, T), with a valueOf call for boxed primitives.
                val prior = code.getOrNull(index - 1)
                val boxed = prior is InvokeInstruction && prior.boxes()
                val valueIndex = index - if (boxed) 2 else 1
                val id: Any? = (code.getOrNull(valueIndex - 1) as? ConstantInstruction)?.constantValue()
                if (id !is String) continue
                val value = code[valueIndex]
                val declared =
                    when {
                        boxed -> {
                            prior.typeSymbol().parameterType(0)
                        }

                        ins.typeSymbol().parameterType(0).displayName() == "Class" -> {
                            val literal: Any? =
                                (code.getOrNull(valueIndex - 2) as? ConstantInstruction)?.constantValue()
                            literal as? ClassDesc ?: continue
                        }

                        // Generic factories erase the enum parameter to Enum or Object.
                        value is FieldInstruction && value.opcode() == Opcode.GETSTATIC -> {
                            value.typeSymbol()
                        }

                        else -> {
                            ins.typeSymbol().parameterType(1)
                        }
                    }
                val type = ruleType(declared.displayName())
                choices = enums[declared]
                val default =
                    when {
                        value is ConstantInstruction -> {
                            value.constantValue()?.toString()
                        }

                        value is FieldInstruction && value.opcode() == Opcode.GETSTATIC -> {
                            value.name().stringValue()
                        }

                        else -> {
                            null
                        }
                    }
                val prefix = lang.ruleRoot(root, id)
                rule =
                    Rule(
                        id,
                        lang["$prefix.desc"],
                        type,
                        fieldLiteral(type, default, choices),
                        true,
                        emptyList(),
                        defaultOptions(type),
                        listOfNotNull(lang["$prefix.extra"]) + lang.numbered("$prefix.extra"),
                        listOfNotNull(lang["$prefix.additional"]) + lang.numbered("$prefix.additional"),
                        emptyList(),
                    )
            }
            val current = rule ?: continue
            if (owner != builder) continue
            rule =
                when (method) {
                    "addValidator" -> {
                        current.copy(
                            validators =
                                current.validators + listOfNotNull(supplier?.let(validators::supplier)),
                        )
                    }

                    "addCategories" -> {
                        current.copy(categories = current.categories + arguments)
                    }

                    "addOptions" -> {
                        current.copy(options = current.options + arguments)
                    }

                    "setCommand" -> {
                        current.copy(categories = current.categories + "command")
                    }

                    "setClient" -> {
                        current.copy(categories = current.categories + "client")
                    }

                    "setHidden" -> {
                        current.copy(categories = current.categories + "Hidden")
                    }

                    "setLenient" -> {
                        current.copy(strict = false)
                    }

                    "setRemoved" -> {
                        null
                    }

                    "build" -> {
                        add(current.withEnumOptions(choices))
                        null
                    }

                    else -> {
                        current
                    }
                }
            arguments.clear()
            supplier = null
        }
    }
