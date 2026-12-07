package labs.cerberus.plugins.example

import java.util.jar.JarFile
import kotlin.test.*

class PluginPackagingTest {
    @Test fun `built jar contains expanded descriptor compiled main and bundled resources`() {
        JarFile(System.getProperty("plugin.jar")).use { jar ->
            val descriptor = jar.getInputStream(checkNotNull(jar.getJarEntry("plugin.yml"))).reader().use { it.readText() }
            assertContains(descriptor, "name: \"${System.getProperty("plugin.name")}\"")
            assertContains(descriptor, "version: \"${System.getProperty("plugin.version")}\"")
            assertContains(descriptor, "main: \"${System.getProperty("plugin.main")}\"")
            assertFalse(descriptor.contains("${'$'}{"))
            assertNotNull(jar.getJarEntry(System.getProperty("plugin.main").replace('.', '/') + ".class"))
            for (resource in listOf("config.yml", "web/index.js", "web/style.css", "META-INF/LICENSE", "META-INF/NOTICE")) assertNotNull(jar.getJarEntry(resource), resource)
        }
    }
    @Test fun `plugin jar does not bundle framework Kotlin or test classes`() {
        JarFile(System.getProperty("plugin.jar")).use { jar ->
            val paths = jar.entries().asSequence().map { it.name }.toList()
            assertFalse(paths.any { it.startsWith("labs/cerberus/ts/") || it.startsWith("kotlin/") || it.startsWith("org/junit/") })
            assertFalse(paths.any { it.endsWith("Test.class") })
        }
    }
}
