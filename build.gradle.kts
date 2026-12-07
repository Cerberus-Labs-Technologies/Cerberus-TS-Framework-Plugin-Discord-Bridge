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
        forRepository { maven { url = uri("https://maven.lavalink.dev/snapshots") } }
        filter { includeGroup("moe.kyokobot.libdave") }
    }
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

// Framework-provided APIs remain compile-only; private voice libraries are bundled below.
val cerberusApi = "labs.cerberus:cerberus-ts-api:$apiVersion"
dependencies {
    compileOnly(cerberusApi)
    testImplementation(cerberusApi)
    compileOnly("com.fasterxml.jackson.module:jackson-module-kotlin:2.23.0")
    compileOnly("io.github.jaredmdobson:concentus:1.0.2")
    implementation("net.dv8tion:JDA:6.7.0") {
        exclude(group = "club.minnced", module = "opus-java")
        exclude(group = "org.jetbrains.kotlin")
        exclude(group = "org.slf4j")
    }
    val daveVersion = "181fdecfa"
    implementation("moe.kyokobot.libdave:adapter-jda:$daveVersion")
    implementation("moe.kyokobot.libdave:impl-jni:$daveVersion")
    runtimeOnly("moe.kyokobot.libdave:natives-linux-x86-64:$daveVersion")
    runtimeOnly("moe.kyokobot.libdave:natives-linux-aarch64:$daveVersion")
    runtimeOnly("moe.kyokobot.libdave:natives-darwin:$daveVersion")
    runtimeOnly("moe.kyokobot.libdave:natives-win-x86-64:$daveVersion")
    testImplementation("io.github.jaredmdobson:concentus:1.0.2")
    testImplementation("com.fasterxml.jackson.module:jackson-module-kotlin:2.23.0")
    testImplementation("org.yaml:snakeyaml:2.7")
    testRuntimeOnly("org.slf4j:slf4j-simple:2.0.17")
    testRuntimeOnly("io.github.classgraph:classgraph:5.0.0")
    testRuntimeOnly("org.hibernate.orm:hibernate-core:7.4.17.Final")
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
    // Framework loads one JAR per plugin, including private runtime libraries and natives.
    duplicatesStrategy = DuplicatesStrategy.EXCLUDE
    from({ configurations.runtimeClasspath.get().filter { it.extension == "jar" && !it.name.startsWith("kotlin-") && !it.name.startsWith("jackson-") && !it.name.startsWith("slf4j-") && !it.name.startsWith("annotations-") }.map { zipTree(it) } }) {
        exclude("META-INF/*.SF", "META-INF/*.RSA", "META-INF/*.DSA", "module-info.class", "META-INF/versions/**/module-info.class")
    }
    from(files("LICENSE", "NOTICE")) { into("META-INF") }
    archiveBaseName.set(pluginName)
    manifest { attributes("Implementation-Title" to pluginName, "Implementation-Version" to project.version.toString(), "Implementation-Vendor" to "Cerberus Labs") }
}

tasks.test {
    useJUnitPlatform()
    // Optional integration run against an independently built current Framework JAR.
    providers.gradleProperty("speakerTestFramework").orNull?.let {
        classpath = files(it) + classpath
        systemProperty("speaker.api.required", "true")
    }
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

dependencyLocking { lockAllConfigurations() }

tasks.register<JavaExec>("uiFixture") {
    group = "verification"
    description = "Run a loopback-only browser fixture with fake voice transports"
    dependsOn(tasks.testClasses)
    classpath = sourceSets.test.get().runtimeClasspath
    mainClass.set("labs.cerberus.plugins.bridge.UiFixtureKt")
}
