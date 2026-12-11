package com.umain.revolver.ksp

import com.google.devtools.ksp.isPublic
import com.google.devtools.ksp.processing.CodeGenerator
import com.google.devtools.ksp.processing.Dependencies
import com.google.devtools.ksp.processing.KSPLogger
import com.google.devtools.ksp.processing.Resolver
import com.google.devtools.ksp.processing.SymbolProcessor
import com.google.devtools.ksp.processing.SymbolProcessorEnvironment
import com.google.devtools.ksp.processing.SymbolProcessorProvider
import com.google.devtools.ksp.symbol.KSAnnotated
import com.google.devtools.ksp.symbol.KSClassDeclaration
import com.google.devtools.ksp.symbol.KSFile
import com.google.devtools.ksp.symbol.KSType
import com.google.devtools.ksp.symbol.KSTypeArgument
import com.google.devtools.ksp.symbol.Variance

/**
 * Gives Kotlin's Swift export the types of every Revolver ViewModel in a module, so no ViewModel
 * declares them by hand.
 *
 * Swift export erases the type parameters of generic classes, so a ViewModel's `state`, `effect`
 * and `emit` reach Swift untyped. For each public class that extends [Options.viewModelBase]
 * directly, this writes Kotlin extensions typed with the class's own type arguments: Swift export
 * bridges them as typed free functions, `getState(viewModel)`, `getEffect(viewModel)` and
 * `emit(viewModel, event:)`.
 *
 * With [Options.swiftProtocol] set, it also writes a Swift file in which every such ViewModel
 * conforms to that protocol through typed members, so one generic Swift wrapper serves them all.
 */
class RevolverSwiftExportProcessor(
    private val codeGenerator: CodeGenerator,
    private val logger: KSPLogger,
    private val options: Options,
) : SymbolProcessor {

    /**
     * The processor's options, read from `ksp { arg(...) }`.
     *
     * @property viewModelBase the qualified name of the base class, `revolver.viewModelBase`.
     * @property swiftProtocol the Swift protocol the ViewModels conform to, `revolver.swiftProtocol`;
     * no Swift file is written without it.
     * @property swiftQualifier how Swift reaches a package's free functions, `revolver.swiftQualifier`,
     * with `{package}` standing for the Kotlin package.
     * @property swiftFileName the name of the Swift file, `revolver.swiftFileName`; unique per module
     * when several modules' files end up in one Swift target.
     * @property swiftImports the Swift modules the file imports besides Kotlin's own,
     * `revolver.swiftImports`, comma-separated: the modules that declare the ViewModels.
     */
    data class Options(
        val viewModelBase: String,
        val swiftProtocol: String?,
        val swiftQualifier: String,
        val swiftFileName: String,
        val swiftImports: List<String>,
    )

    private var processed = false

    override fun process(resolver: Resolver): List<KSAnnotated> {
        if (processed) return emptyList()
        processed = true

        val viewModels = resolver.getAllFiles()
            .flatMap { file -> file.declarations.filterIsInstance<KSClassDeclaration>().map { file to it } }
            .filter { (_, declaration) -> declaration.isPublic() }
            .mapNotNull { (file, declaration) -> typeArgumentsOf(declaration)?.let { TypedViewModel(file, declaration, it) } }
            .toList()

        viewModels.forEach(::writeKotlin)
        options.swiftProtocol?.let { writeSwift(viewModels, it) }
        return emptyList()
    }

    private fun typeArgumentsOf(declaration: KSClassDeclaration): List<KSTypeArgument>? {
        val base = declaration.superTypes
            .map { it.resolve() }
            .firstOrNull { it.declaration.qualifiedName?.asString() == options.viewModelBase }
            ?: return null
        if (base.arguments.size != 3) {
            logger.warn("${declaration.qualifiedName?.asString()} extends ${options.viewModelBase} without three type arguments; skipped", declaration)
            return null
        }
        return base.arguments
    }

    private fun writeKotlin(viewModel: TypedViewModel) {
        val (event, state, effect) = viewModel.typeArguments.map { render(it) }
        val receiver = viewModel.declaration.qualifiedName!!.asString()
        val base = "${options.viewModelBase}<$event, $state, $effect>"
        val packageName = viewModel.declaration.packageName.asString()
        val code = buildString {
            appendLine("@file:OptIn(kotlinx.coroutines.ExperimentalForInheritanceCoroutinesApi::class, kotlin.experimental.ExperimentalObjCRefinement::class)")
            appendLine("@file:Suppress(\"EXTENSION_SHADOWED_BY_MEMBER\", \"RedundantVisibilityModifier\")")
            appendLine()
            if (packageName.isNotEmpty()) {
                appendLine("package $packageName")
                appendLine()
            }
            appendLine("@kotlin.native.ShouldRefineInSwift")
            appendLine("public val $receiver.state: kotlinx.coroutines.flow.StateFlow<$state>")
            appendLine("    get() = object : kotlinx.coroutines.flow.StateFlow<$state> by (this as $base).state {}")
            appendLine()
            appendLine("@kotlin.native.ShouldRefineInSwift")
            appendLine("public val $receiver.effect: kotlinx.coroutines.flow.SharedFlow<$effect>")
            appendLine("    get() = object : kotlinx.coroutines.flow.SharedFlow<$effect> by (this as $base).effect {}")
            appendLine()
            appendLine("@kotlin.native.ShouldRefineInSwift")
            appendLine("public fun $receiver.emit(event: $event): Unit = (this as $base).emit(event)")
        }
        codeGenerator.createNewFile(
            Dependencies(aggregating = false, viewModel.file),
            packageName,
            "${viewModel.declaration.simpleName.asString()}SwiftExport",
        ).use { it.write(code.toByteArray()) }
    }

    private fun writeSwift(viewModels: List<TypedViewModel>, protocol: String) {
        if (viewModels.isEmpty()) return
        val code = buildString {
            val imports = buildList {
                if (options.swiftQualifier.startsWith("ExportedKotlinPackages")) add("ExportedKotlinPackages")
                add("KotlinCoroutineSupport")
                addAll(options.swiftImports)
            }
            imports.distinct().forEach { appendLine("import $it") }
            viewModels.forEach { viewModel ->
                val packageName = viewModel.declaration.packageName.asString()
                val qualifier = options.swiftQualifier.replace("{package}", packageName)
                val (event, state, effect) = viewModel.typeArguments.map { swiftName(it) }
                appendLine()
                appendLine("extension $qualifier.${viewModel.declaration.simpleName.asString()}: $protocol {")
                appendLine("    public var typedState: any KotlinTypedStateFlow<$state> { $qualifier.getState(self) }")
                appendLine("    public var typedEffect: any KotlinTypedSharedFlow<$effect> { $qualifier.getEffect(self) }")
                appendLine("    public func send(_ event: $event) { $qualifier.emit(self, event: event) }")
                appendLine("}")
            }
        }
        codeGenerator.createNewFileByPath(
            Dependencies(aggregating = true, *viewModels.map { it.file }.toTypedArray()),
            "swift/${options.swiftFileName}",
            "swift",
        ).use { it.write(code.toByteArray()) }
    }

    private fun swiftName(argument: KSTypeArgument): String {
        val declaration = argument.type!!.resolve().declaration
        val packageName = declaration.packageName.asString()
        val nameInPackage = declaration.qualifiedName!!.asString().removePrefix("$packageName.")
        return options.swiftQualifier.replace("{package}", packageName) + "." + nameInPackage
    }

    private fun render(argument: KSTypeArgument): String {
        if (argument.variance == Variance.STAR) return "*"
        return render(argument.type!!.resolve())
    }

    private fun render(type: KSType): String {
        val name = type.declaration.qualifiedName!!.asString()
        val arguments = type.arguments.takeIf { it.isNotEmpty() }?.joinToString(prefix = "<", postfix = ">") { render(it) }.orEmpty()
        return name + arguments + if (type.isMarkedNullable) "?" else ""
    }

    private data class TypedViewModel(
        val file: KSFile,
        val declaration: KSClassDeclaration,
        val typeArguments: List<KSTypeArgument>,
    )
}

/** Creates [RevolverSwiftExportProcessor] with the options given to KSP. */
class RevolverSwiftExportProcessorProvider : SymbolProcessorProvider {
    override fun create(environment: SymbolProcessorEnvironment): SymbolProcessor =
        RevolverSwiftExportProcessor(
            codeGenerator = environment.codeGenerator,
            logger = environment.logger,
            options = RevolverSwiftExportProcessor.Options(
                viewModelBase = environment.options["revolver.viewModelBase"] ?: "com.umain.revolver.RevolverViewModel",
                swiftProtocol = environment.options["revolver.swiftProtocol"],
                swiftQualifier = environment.options["revolver.swiftQualifier"] ?: "ExportedKotlinPackages.{package}",
                swiftFileName = environment.options["revolver.swiftFileName"] ?: "RevolverViewModels",
                swiftImports = environment.options["revolver.swiftImports"]
                    ?.split(",")
                    ?.map { it.trim() }
                    ?.filter { it.isNotEmpty() }
                    .orEmpty(),
            ),
        )
}
