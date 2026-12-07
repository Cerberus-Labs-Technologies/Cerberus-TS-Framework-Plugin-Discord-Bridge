import org.gradle.api.artifacts.component.ModuleComponentIdentifier

plugins {
    kotlin("jvm") version "2.4.21"
}

val pluginName = providers.gradleProperty("pluginName").get()
val pluginMainClass = providers.gradleProperty("pluginMainClass").get()
val apiVersion = providers.gradleProperty("cerberusApiVersion").get()
group = providers.gradleProperty("pluginGroup").get()
version = providers.gradleProperty("pluginVersion").get()
require(pluginName.matches(Regex("[a-z][a-z0-9_.-]{0,59}"))) { "pluginName must be a lowercase plugin ID." }
require(version.toString().matches(Regex("[A-Za-z0-9_.+-]+"))) { "pluginVersion contains unsupported characters." }

repositories {
    mavenCentral()
    exclusiveContent {
        forRepository {
            ivy {
                name = "CerberusApiReleases"
                url = uri("https://github.com/Cerberus-Labs-Technologies/Cerberus-TS-Framework/releases/download")
                patternLayout { artifact("api-[revision]/[artifact]-[revision](-[classifier]).[ext]") }
                metadataSources { artifact() }
            }
        }
        filter { includeModule("labs.cerberus", "cerberus-ts-api") }
    }
}

kotlin { jvmToolchain(21) }

// Framework and Kotlin are provided by the bot. This build creates a plain plugin JAR.
val cerberusApi = "labs.cerberus:cerberus-ts-api:$apiVersion"
dependencies {
    compileOnly(cerberusApi)
    testImplementation(cerberusApi)
    testImplementation(kotlin("test-junit5"))
    testImplementation("org.junit.jupiter:junit-jupiter:5.14.1")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher:1.14.1")
}

tasks.processResources {
    val properties = mapOf("pluginName" to pluginName, "pluginVersion" to project.version.toString(), "pluginMainClass" to pluginMainClass)
    inputs.properties(properties)
    filesMatching("plugin.yml") { expand(properties) }
}

tasks.jar {
    from(files("LICENSE", "NOTICE")) { into("META-INF") }
    archiveBaseName.set(pluginName)
    manifest { attributes("Implementation-Title" to pluginName, "Implementation-Version" to project.version.toString(), "Implementation-Vendor" to "Cerberus Labs") }
}

tasks.test {
    useJUnitPlatform()
    dependsOn(tasks.jar)
    systemProperty("plugin.jar", tasks.jar.flatMap { it.archiveFile }.get().asFile.absolutePath)
    systemProperty("plugin.name", pluginName)
    systemProperty("plugin.version", project.version.toString())
    systemProperty("plugin.main", pluginMainClass)
}

// IntelliJ downloads sources separately from compilation. Verify those artifacts explicitly in CI.
val ideSources = configurations.create("ideSources") {
    isCanBeConsumed = false
    isCanBeResolved = true
    isTransitive = false
    withDependencies {
        val modules = listOf("compileClasspath", "testCompileClasspath", "testRuntimeClasspath")
            .flatMap { configurations.getByName(it).incoming.artifacts.artifacts }
            .mapNotNull { it.id.componentIdentifier as? ModuleComponentIdentifier }
            .distinct()
        modules.forEach { module ->
            add(project.dependencies.create("${module.group}:${module.module}:${module.version}:sources@jar"))
        }
    }
}

tasks.register("verifyIdeSources") {
    group = "verification"
    description = "Resolve and verify IDE source JARs for the selected compile and test dependencies"
    inputs.files(ideSources).withPropertyName("ideSourceJars")
    doLast { logger.lifecycle("Verified IDE source JARs for ${inputs.files.files.size} dependencies.") }
}
