package dev.crec.generator.processor

import dev.crec.generator.repo.Extension
import java.lang.classfile.Attributes
import java.lang.classfile.ClassFile
import java.util.zip.ZipInputStream

class Processor {
    suspend fun processVersion(dto: Extension, jarBytes: ByteArray) {
        val candidateFiles = mutableListOf<ByteArray>()

        ZipInputStream(jarBytes.inputStream()).use {
            var entry = it.nextEntry
            while (entry != null) {
                val name = entry.name.lowercase()
                if (name.endsWith("settings.class")) {
                    candidateFiles += it.readAllBytes()
                }
                entry = it.nextEntry
            }
        }

        val model = ClassFile.of().parse(jarBytes)
        model.fields().forEach { field ->
            field.findAttribute(Attributes.runtimeVisibleAnnotations()).ifPresent { attribute ->
                val annotations = attribute.annotations().filter {
                    it.className().stringValue().lowercase().endsWith("rule.class")
                }
                println(field.fieldName().stringValue())
                annotations.forEach { ann ->
                    println(ann.className().stringValue())
                    ann.elements().forEach { elem ->
                        println(elem.name().stringValue())
                        println(elem.value())
                    }
                }
                println()
            }
        }
    }
}