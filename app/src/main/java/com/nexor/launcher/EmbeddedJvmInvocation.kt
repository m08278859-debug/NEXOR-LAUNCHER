package com.nexor.launcher

/**
 * Converts launcher metadata into JNI_CreateJavaVM options.
 *
 * JNI invocation does not accept the command-line "-cp <path>" pair, so the
 * classpath is passed as the java.class.path system property instead.
 */
internal data class EmbeddedJvmInvocation(
    val mainClass: String,
    val vmOptions: List<String>,
    val gameArguments: List<String>
)

internal object EmbeddedJvmInvocationBuilder {
    fun build(configuration: MinecraftLaunchConfiguration): EmbeddedJvmInvocation {
        require(configuration.classpath.isNotEmpty()) { "Minecraft classpath is empty" }
        require(configuration.classpath.all { it.isFile }) { "Minecraft classpath contains missing files" }
        require(configuration.mainClass.matches(Regex("[A-Za-z0-9_.$]+"))) {
            "Invalid Minecraft main class"
        }

        val args = configuration.jvmArguments
        val normalized = mutableListOf<String>()
        var index = 0
        while (index < args.size) {
            val current = args[index]
            when (current) {
                "-cp", "-classpath", "--class-path" -> {
                    require(index + 1 < args.size) { "JVM classpath option has no value" }
                    index += 2
                }
                "-jar", "-version", "--version", "-help", "--help" -> {
                    throw IllegalArgumentException("Unsupported JVM launcher option: $current")
                }
                else -> {
                    require(!current.contains(Regex("""\$\{[^}]+}"""))) {
                        "Unresolved JVM placeholder: $current"
                    }
                    require(current.isNotBlank()) { "Empty JVM option" }
                    normalized += current
                    index++
                }
            }
        }

        val classpath = configuration.classpath
            .map { it.canonicalFile }
            .distinctBy { it.path }
            .joinToString(java.io.File.pathSeparator) { it.absolutePath }

        normalized.removeAll { it.startsWith("-Djava.class.path=") }
        normalized += "-Djava.class.path=$classpath"

        require(configuration.gameArguments.none { it.contains(Regex("""\$\{[^}]+}""")) }) {
            "Unresolved game argument placeholder"
        }

        return EmbeddedJvmInvocation(
            mainClass = configuration.mainClass,
            vmOptions = normalized,
            gameArguments = configuration.gameArguments.toList()
        )
    }
}
