package dev.crec.generator.processor

import com.sun.source.tree.AnnotationTree
import com.sun.source.tree.AssignmentTree
import com.sun.source.tree.BinaryTree
import com.sun.source.tree.ClassTree
import com.sun.source.tree.ExpressionTree
import com.sun.source.tree.IdentifierTree
import com.sun.source.tree.LiteralTree
import com.sun.source.tree.MemberSelectTree
import com.sun.source.tree.MethodInvocationTree
import com.sun.source.tree.MethodTree
import com.sun.source.tree.NewArrayTree
import com.sun.source.tree.NewClassTree
import com.sun.source.tree.ParenthesizedTree
import com.sun.source.tree.ReturnTree
import com.sun.source.tree.Tree
import com.sun.source.tree.TypeCastTree
import com.sun.source.tree.UnaryTree
import com.sun.source.tree.VariableTree
import com.sun.source.util.JavacTask
import dev.crec.generator.config.CarpetExtension
import java.net.URI
import javax.lang.model.element.Modifier
import javax.tools.Diagnostic
import javax.tools.DiagnosticCollector
import javax.tools.JavaFileObject
import javax.tools.SimpleJavaFileObject
import javax.tools.ToolProvider

private class JavaText(
    index: Int,
    private val text: String,
) : SimpleJavaFileObject(URI.create("string:///Source$index.java"), JavaFileObject.Kind.SOURCE) {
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

    fun collect(
        tree: ClassTree,
        selected: Boolean,
    ) {
        classes += tree
        if (selected) {
            settings += tree
        }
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
    val rules = linkedSetOf<Rule>()
    for (owner in settings) {
        for (field in owner.members.filterIsInstance<VariableTree>()) {
            val annotation =
                project.ruleAnnotation(field.modifiers.annotations) {
                    it.annotationType.toString().substringAfterLast('.')
                } ?: continue
            rules += index.rule(project, owner, field, annotation)
        }
    }
    return rules.toList()
}

private data class Constant(
    val owner: ClassTree,
    val field: VariableTree,
)

private class SourceIndex(
    classes: List<ClassTree>,
    private val lang: Map<String, String>,
    private val external: Map<String, String>,
    private val externalEnums: Map<String, List<String>>,
) {
    private val types = classes.groupBy { it.simpleName.toString() }
    private val constants =
        buildList {
            for (owner in classes) {
                for (field in owner.members.filterIsInstance<VariableTree>()) {
                    if (Modifier.FINAL in field.modifiers.flags && field.initializer != null) {
                        add(Constant(owner, field))
                    }
                }
            }
        }.groupBy { it.field.name.toString() }

    private fun constant(
        expr: ExpressionTree,
        owner: ClassTree,
        depth: Int,
    ): String? {
        val name = expr.toString().substringAfterLast('.')
        val qualifier = (expr as? MemberSelectTree)?.expression?.toString()?.substringAfterLast('.')
        if (qualifier == "Boolean" && "Boolean" !in types && name in setOf("TRUE", "FALSE")) {
            return name.lowercase()
        }

        val candidates = constants[name].orEmpty()
        val match =
            if (qualifier != null) {
                candidates.singleOrNull { it.owner.simpleName.toString() == qualifier }
            } else {
                candidates.singleOrNull { it.owner === owner } ?: candidates.singleOrNull()
            }
        if (match == null) return null
        return value(match.field.initializer, match.owner, depth + 1)
    }

    private fun value(
        expr: ExpressionTree?,
        owner: ClassTree,
        depth: Int = 0,
    ): String? {
        if (depth > 12) return null

        fun resolve(arg: ExpressionTree) = value(arg, owner, depth + 1)
        return when (expr) {
            is LiteralTree -> {
                expr.value?.toString()
            }

            is ParenthesizedTree -> {
                resolve(expr.expression)
            }

            is TypeCastTree -> {
                val raw = resolve(expr.expression) ?: return null
                val target = expr.type.toString()
                if (target == "boolean" || target == "String") {
                    return raw
                }
                val n: Number =
                    if (expr.expression.kind == Tree.Kind.CHAR_LITERAL) {
                        raw.single().code
                    } else {
                        raw.toLongOrNull() ?: raw.toDoubleOrNull() ?: return null
                    }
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

            is UnaryTree -> {
                if (expr.kind == Tree.Kind.UNARY_MINUS) resolve(expr.expression)?.let { "-$it" } else null
            }

            is IdentifierTree,
            is MemberSelectTree,
            -> {
                constant(expr, owner, depth)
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

            else -> {
                null
            }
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

    private fun enumChoices(
        declaredType: String,
        type: String,
    ): List<String> {
        if (declaredType !in types) {
            val matches =
                externalEnums.filterKeys {
                    it.substringAfterLast('/').substringAfterLast('$') == declaredType
                }
            return matches.values.singleOrNull().orEmpty()
        }

        val declaration = types[declaredType]?.singleOrNull() ?: return emptyList()
        if (declaration.kind != Tree.Kind.ENUM) {
            return emptyList()
        }
        val choices = mutableListOf<String>()
        for (field in declaration.members.filterIsInstance<VariableTree>()) {
            if (field.initializer is NewClassTree && field.type.toString() == type) {
                choices.add(field.name.toString().lowercase())
            }
        }
        return choices
    }

    private fun attributeValue(
        expr: ExpressionTree,
        owner: ClassTree,
    ): String? {
        if (expr is MemberSelectTree && expr.identifier.toString() == "class") {
            return expr.expression.toString()
        }
        val resolved = value(expr, owner)
        if (resolved != null) return resolved
        return when (expr) {
            is MemberSelectTree,
            is IdentifierTree,
            -> expr.toString().substringAfterLast('.')

            else -> null
        }
    }

    fun rule(
        project: CarpetExtension,
        owner: ClassTree,
        field: VariableTree,
        ann: AnnotationTree,
    ): Rule {
        val assignments = ann.arguments.filterIsInstance<AssignmentTree>()
        val attrs = assignments.associate { it.variable.toString() to it.expression }

        fun attr(key: String): List<String> {
            val expr = attrs[key] ?: return emptyList()
            val items = (expr as? NewArrayTree)?.initializers ?: listOf(expr)
            return items.mapNotNull { attributeValue(it, owner) }
        }

        val id = attr("name").firstOrNull()?.ifBlank { null } ?: field.name.toString()
        val root = lang.ruleRoot(project.rulesRoot, id)

        fun texts(key: String) = listOfNotNull(lang["$root.$key"]) + lang.numbered("$root.$key")

        val declaredType = field.type.toString().substringAfterLast('.')
        val type = ruleType(declaredType)
        val choices = enumChoices(declaredType, type)
        val default =
            when {
                field.initializer == null -> {
                    primitiveDefault(declaredType)
                }

                choices.isNotEmpty() -> {
                    field.initializer
                        .toString()
                        .substringAfterLast('.')
                        .lowercase()
                        .takeIf { it in choices }
                }

                else -> {
                    value(field.initializer, owner)
                }
            }
        val categories = attr("categories").ifEmpty { attr("category") }
        val validators = (attr("validate") + attr("validators")).map(::validator)
        val rule =
            Rule(
                name = lang["$root.name"]?.takeIf { it.isNotBlank() } ?: id,
                description = lang["$root.desc"]?.takeIf { it.isNotBlank() } ?: attr("desc").firstOrNull(),
                type = type,
                value = default,
                strict = attr("strict").firstOrNull() != "false",
                categories = categories.map { it.lowercase() },
                options = attr("options").ifEmpty { defaultOptions(type) },
                extras = texts("extra").ifEmpty { attr("extra") },
                validators = (validators + texts("additional")).distinct(),
                conditions = attr("conditions"),
            )
        return rule.withEnumOptions(choices)
    }
}
