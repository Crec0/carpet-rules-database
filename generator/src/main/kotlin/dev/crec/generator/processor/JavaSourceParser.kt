package dev.crec.generator.processor

import com.sun.source.tree.*
import com.sun.source.util.JavacTask
import dev.crec.generator.config.CarpetExtension
import java.net.URI
import javax.lang.model.element.Modifier
import javax.tools.*

private class JavaText(index: Int, private val text: String) :
    SimpleJavaFileObject(URI.create("string:///Source$index.java"), JavaFileObject.Kind.SOURCE) {
    override fun getCharContent(ignoreEncodingErrors: Boolean) = text
}

internal fun parseJavaSources(
    project: CarpetExtension,
    files: Map<String, String>,
    lang: Map<String, String>,
    external: Map<String, String> = emptyMap(),
    externalEnums: Map<String, List<String>> = emptyMap(),
): List<Rule> {
    val compiler = ToolProvider.getSystemJavaCompiler() ?: error("Java source parsing requires a JDK")
    val diagnostics = DiagnosticCollector<JavaFileObject>()
    val paths = files.keys.toList()
    val sources = files.values.mapIndexed(::JavaText)
    val classes = mutableListOf<ClassTree>()
    val settings = mutableListOf<ClassTree>()
    fun collect(tree: ClassTree, selected: Boolean) {
        classes += tree
        if (selected) settings += tree
        tree.members.filterIsInstance<ClassTree>().forEach { collect(it, selected) }
    }
    if (sources.isEmpty()) return emptyList()
    compiler.getStandardFileManager(diagnostics, null, Charsets.UTF_8).use { manager ->
        val task =
            compiler.getTask(null, manager, diagnostics, listOf("-proc:none"), null, sources) as JavacTask
        for ((index, unit) in task.parse().withIndex()) {
            val path = paths[index].removeSuffix(".java")
            val selected = project.isSettings(path)
            if (selected) {
                val issue =
                    diagnostics.diagnostics.firstOrNull {
                        it.kind == Diagnostic.Kind.ERROR && it.source?.toUri() == unit.sourceFile.toUri()
                    }
                require(issue == null) { "$path.java:${issue?.lineNumber}: ${issue?.getMessage(null)}" }
            }
            unit.typeDecls.filterIsInstance<ClassTree>().forEach { collect(it, selected) }
        }
    }
    val index = SourceIndex(classes, lang, external, externalEnums)
    return settings
        .flatMap { owner ->
            owner.members.filterIsInstance<VariableTree>().mapNotNull { field ->
                val annotations = field.modifiers.annotations
                fun AnnotationTree.name() = annotationType.toString().substringAfterLast('.')
                val annotation =
                    annotations.firstOrNull { it.name() in project.annotations }
                        ?: annotations.firstOrNull { it.name() == "Rule" }
                        ?: annotations.firstOrNull { it.name().endsWith("Rule") }
                        ?: return@mapNotNull null
                index.rule(project, owner, field, annotation)
            }
        }
        .distinct()
}

private class SourceIndex(
    classes: List<ClassTree>,
    private val lang: Map<String, String>,
    private val external: Map<String, String>,
    private val externalEnums: Map<String, List<String>>,
) {
    private val types = classes.groupBy { it.simpleName.toString() }
    private val constants =
        classes
            .flatMap { owner ->
                owner.members
                    .filterIsInstance<VariableTree>()
                    .filter { Modifier.FINAL in it.modifiers.flags && it.initializer != null }
                    .map { owner to it }
            }
            .groupBy { it.second.name.toString() }

    private fun value(expr: ExpressionTree?, owner: ClassTree, depth: Int = 0): String? {
        if (depth > 12) return null
        fun resolve(arg: ExpressionTree) = value(arg, owner, depth + 1)
        return when (expr) {
            is LiteralTree -> expr.value?.toString()
            is ParenthesizedTree -> resolve(expr.expression)
            is TypeCastTree -> {
                val raw = resolve(expr.expression) ?: return null
                val target = expr.type.toString()
                if (target == "boolean" || target == "String") return raw
                val n: Number =
                    if (expr.expression.kind == Tree.Kind.CHAR_LITERAL) raw.single().code
                    else raw.toLongOrNull() ?: raw.toDoubleOrNull() ?: return null
                when (target) {
                    "byte" -> n.toInt().toByte()
                    "short" -> n.toInt().toShort()
                    "int" -> n.toInt()
                    "long" -> n.toLong()
                    "float" -> n.toFloat()
                    "double" -> n.toDouble()
                    "char" -> n.toInt().toChar()
                    else -> return null
                }.toString()
            }
            is BinaryTree -> {
                if (expr.kind != Tree.Kind.PLUS) return null
                val left = resolve(expr.leftOperand) ?: return null
                val right = resolve(expr.rightOperand) ?: return null
                if (left.toDoubleOrNull() != null && right.toDoubleOrNull() != null) return null
                left + right
            }

            is UnaryTree ->
                if (expr.kind == Tree.Kind.UNARY_MINUS) resolve(expr.expression)?.let { "-$it" } else null
            is IdentifierTree,
            is MemberSelectTree -> {
                val name = expr.toString().substringAfterLast('.')
                val qualifier = (expr as? MemberSelectTree)?.expression?.toString()?.substringAfterLast('.')
                if (qualifier == "Boolean" && "Boolean" !in types && name in setOf("TRUE", "FALSE"))
                    return name.lowercase()
                val candidates = constants[name].orEmpty()
                val found =
                    if (qualifier != null)
                        candidates.singleOrNull { it.first.simpleName.toString() == qualifier }
                    else candidates.singleOrNull { it.first === owner } ?: candidates.singleOrNull()
                found?.let { value(it.second.initializer, it.first, depth + 1) }
            }

            is MethodInvocationTree -> {
                val method = expr.methodSelect.toString().removePrefix("java.lang.")
                val wrapper = method.removeSuffix(".valueOf")
                if (method.endsWith(".valueOf") && wrapper in boxedTypes && wrapper !in types) {
                    val argument = expr.arguments.singleOrNull() as? LiteralTree ?: return null
                    if (argument.value is String) return null
                    return argument.value?.toString()
                }
                val args = expr.arguments.map { resolve(it) ?: return null }
                val key = args.firstOrNull() ?: return null
                val template = translation(key) ?: return null
                interpolate(template, args.drop(1))
            }

            else -> null
        }
    }

    private fun translation(key: String) =
        lang[key] ?: lang.filterKeys { it.endsWith(".$key") }.values.singleOrNull()

    private fun validator(name: String): String {
        val simple = name.substringAfterLast('.')
        val type = types[simple]?.singleOrNull()
        if (type != null) {
            val methods = type.members.filterIsInstance<MethodTree>()
            for (method in listOf("description", "errorMessage")) {
                val body = methods.firstOrNull { it.name.toString() == method }?.body ?: continue
                val ret = body.statements.singleOrNull() as? ReturnTree ?: continue
                val text = value(ret.expression, type)?.takeIf { it.isNotBlank() } ?: continue
                return translation(text) ?: text
            }
        }
        return external
            .filterKeys { it.substringAfterLast('/').substringAfterLast('$') == simple }
            .values
            .distinct()
            .singleOrNull() ?: translation(simple) ?: simple
    }

    fun rule(project: CarpetExtension, owner: ClassTree, field: VariableTree, ann: AnnotationTree): Rule {
        val attrs =
            ann.arguments.filterIsInstance<AssignmentTree>().associate {
                it.variable.toString() to it.expression
            }

        fun attr(key: String): List<String> {
            val expr = attrs[key] ?: return emptyList()
            return ((expr as? NewArrayTree)?.initializers ?: listOf(expr)).mapNotNull {
                if (it is MemberSelectTree && it.identifier.toString() == "class") it.expression.toString()
                else
                    value(it, owner)
                        ?: when (it) {
                            is MemberSelectTree,
                            is IdentifierTree -> it.toString().substringAfterLast('.')
                            else -> null
                        }
            }
        }

        val id = attr("name").firstOrNull()?.ifBlank { null } ?: field.name.toString()
        val root = lang.ruleRoot(project.rulesRoot, id)
        fun texts(key: String) = listOfNotNull(lang["$root.$key"]) + lang.numbered("$root.$key")

        val declaredType = field.type.toString().substringAfterLast('.')
        val type = ruleType(declaredType)
        val enum = types[declaredType]?.singleOrNull()?.takeIf { it.kind == Tree.Kind.ENUM }
        val choices =
            enum
                ?.members
                ?.filterIsInstance<VariableTree>()
                ?.filter { it.initializer is NewClassTree && it.type.toString() == type }
                ?.map { it.name.toString().lowercase() }
                ?: if (declaredType in types) emptyList()
                else
                    externalEnums
                        .filterKeys {
                            it.substringAfterLast('/').substringAfterLast('$') == declaredType
                        }
                        .values
                        .singleOrNull()
                        .orEmpty()
        val default =
            when {
                field.initializer == null -> primitiveDefault(declaredType)
                choices.isNotEmpty() ->
                    field.initializer.toString().substringAfterLast('.').lowercase().takeIf { it in choices }
                else -> value(field.initializer, owner)
            }
        return Rule(
                lang["$root.name"]?.takeIf { it.isNotBlank() } ?: id,
                lang["$root.desc"]?.takeIf { it.isNotBlank() } ?: attr("desc").firstOrNull(),
                type,
                default,
                attr("strict").firstOrNull() != "false",
                attr("categories").ifEmpty { attr("category") }.map { it.lowercase() },
                attr("options").ifEmpty { if (type == "boolean") listOf("true", "false") else emptyList() },
                texts("extra").ifEmpty { attr("extra") },
                ((attr("validate") + attr("validators")).map(::validator) + texts("additional")).distinct(),
                attr("conditions"),
            )
            .withEnumOptions(choices)
    }
}
