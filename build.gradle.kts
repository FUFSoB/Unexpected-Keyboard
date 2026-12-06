import com.android.build.gradle.internal.api.BaseVariantOutputImpl
import java.io.FileOutputStream
import java.net.URI
import javax.inject.Inject

plugins {
  id("com.android.application") version "8.13.2"
}

dependencies {
  // Following versions of androidx.window require sdk version 23
  implementation("androidx.window:window-java:1.4.0")
  implementation("androidx.core:core:1.16.0") // Version 1.17.0 available with sdk 36
  implementation("androidx.autofill:autofill:1.3.0")
  testImplementation("junit:junit:4.13.2")
}

android {
  namespace = "juloo.keyboard2"
  compileSdkVersion = "android-36"

  defaultConfig {
    applicationId = "juloo.keyboard2"
    minSdk = 21
    targetSdk { version = release(36) }
    versionCode = 58
    versionName = "2.2.1"
    vectorDrawables.generatedDensities() // Reproducibility
  }

  // The Japanese dictionary is mapped in memory from the APK, which requires
  // it to be stored uncompressed.
  androidResources {
    noCompress += "jadict"
  }

  sourceSets {
    named("main") {
      manifest.srcFile("AndroidManifest.xml")
      java.srcDirs("srcs/juloo.keyboard2", "vendor/cdict/java/juloo.cdict")
      res.srcDirs("res", "build/generated-resources")
      assets.srcDirs("assets")
      // Bundle dictionaries into the app: a directory containing
      // "dictionaries/<name>.dict" files.
      System.getenv("BUNDLED_DICTIONARIES")?.let { assets.srcDir(it) }
    }

    named("test") {
      java.srcDirs("test")
    }

    // The Japanese dictionary is built into debug builds, see
    // [genJaDictionary].
    named("debug") {
      assets.srcDirs("build/generated-assets/debug")
    }
  }

  externalNativeBuild {
    ndkBuild {
      path = file("vendor/Android.mk")
    }
  }

  signingConfigs {
    // Debug builds will always be signed. If no environment variables are set, a default
    // keystore will be initialized by the task initDebugKeystore and used. This keystore
    // can be uploaded to GitHub secrets by following instructions in CONTRIBUTING.md
    // in order to always receive correctly signed debug APKs from the CI.
    named("debug") {
      storeFile = file(System.getenv("DEBUG_KEYSTORE") ?: "debug.keystore")
      storePassword = System.getenv("DEBUG_KEYSTORE_PASSWORD") ?: "debug0"
      keyAlias = System.getenv("DEBUG_KEY_ALIAS") ?: "debug"
      keyPassword = System.getenv("DEBUG_KEY_PASSWORD") ?: "debug0"
    }

    create("release") {
      val ks = System.getenv("RELEASE_KEYSTORE")
      if (ks != null) {
        storeFile = file(ks)
        storePassword = System.getenv("RELEASE_KEYSTORE_PASSWORD")
        keyAlias = System.getenv("RELEASE_KEY_ALIAS")
        keyPassword = System.getenv("RELEASE_KEY_PASSWORD")
      }
    }
  }

  buildTypes {
    named("release") {
      isMinifyEnabled = true
      proguardFiles(
        getDefaultProguardFile("proguard-android-optimize.txt"),
        "proguard-rules.pro")
      isShrinkResources = true
      isDebuggable = false
      resValue("string", "app_name", "@string/app_name_release")
      signingConfig = signingConfigs["release"]
      isCrunchPngs = false // Reproducibility
    }

    named("debug") {
      isMinifyEnabled = false
      isShrinkResources = false
      isDebuggable = true
      applicationIdSuffix = ".debug"
      resValue("string", "app_name", "@string/app_name_debug")
      resValue("bool", "debug_logs", "true")
      signingConfig = signingConfigs["debug"]
    }
  }

  compileOptions {
    sourceCompatibility = JavaVersion.VERSION_1_8
    targetCompatibility = JavaVersion.VERSION_1_8
  }
}


// This raises an error with an informative message instead of the confusing
// ndk-build errors that occur when submodules are not initialized.
gradle.projectsEvaluated {
  if (!file("vendor/cdict/java").exists())
    throw GradleException("Git submodules not initialized. Run 'git submodule update --init'")
}

val buildKeyboardFont by tasks.registering(Exec::class) {
  val `in` = projectDir.resolve("srcs/special_font")
  val out = layout.projectDirectory.file("assets/special_font.ttf")
  inputs.dir(`in`)
  outputs.file(out)
  doFirst { println("\nBuilding assets/special_font.ttf") }
  workingDir = `in`
  val svgFiles = `in`.listFiles()!!.filter {
    it.isFile && it.name.endsWith(".svg")
  }.toTypedArray()
  commandLine("fontforge", "-lang=ff", "-script", "build.pe", out.asFile.absolutePath, *svgFiles)
}

val genEmojis by tasks.registering(Exec::class) {
  doFirst { println("\nGenerating res/raw/emojis.txt") }
  workingDir = projectDir
  commandLine("python", "gen_emoji.py")
}

val genLayoutsList by tasks.registering(Exec::class) {
  inputs.dir(projectDir.resolve("srcs/layouts"))
  outputs.file(projectDir.resolve("res/values/layouts.xml"))
  doFirst { println("\nGenerating res/values/layouts.xml") }
  workingDir = projectDir
  commandLine("python", "gen_layouts.py")
}

val genMethodXml by tasks.registering(Exec::class) {
  val out = projectDir.resolve("res/xml/method.xml")
  inputs.file(projectDir.resolve("gen_method_xml.py"))
  inputs.file(projectDir.resolve("res/values/dictionaries.xml"))
  outputs.file(out)
  doFirst { println("\nGenerating res/xml/method.xml") }
  doFirst { standardOutput = FileOutputStream(out) }
  workingDir = projectDir
  commandLine("python", "gen_method_xml.py")
}

val checkKeyboardLayouts by tasks.registering(Exec::class) {
  inputs.dir(projectDir.resolve("srcs/layouts"))
  inputs.file(projectDir.resolve("srcs/juloo.keyboard2/KeyValue.java"))
  outputs.file(projectDir.resolve("check_layout.output"))
  doFirst { println("\nChecking layouts") }
  workingDir = projectDir
  commandLine("python", "check_layout.py")
}

val compileComposeSequences by tasks.registering(Exec::class) {
  val `in` = projectDir.resolve("srcs/compose")
  val out = projectDir.resolve("srcs/juloo.keyboard2/ComposeKeyData.java")
  inputs.dir(`in`)
  outputs.file(out)
  doFirst { println("\nGenerating $out") }
  val sequences = `in`.listFiles { it: File ->
    !it.name.endsWith(".py") && !it.name.endsWith(".md")
  }!!.map { it.absolutePath }.toTypedArray()
  workingDir = projectDir
  commandLine("python", `in`.resolve("compile.py").absolutePath, *sequences)
  doFirst { standardOutput = FileOutputStream(out) }
}

// Japanese dictionary, generated from the dictionary of Mozc. The data is
// downloaded once into the build directory.
val mozcCommit = "40437a0731f6b358a5478b74f346e8c121c37342"
val mozcDataDir = layout.buildDirectory.dir("mozc_dictionary_oss")
val mozcDataFiles = listOf("README.txt", "connection_single_column.txt") +
  (0..9).map { "dictionary0$it.txt" }

val downloadMozcDictionary by tasks.registering {
  // Local copies: the actions must not refer to the script, which the
  // configuration cache can't serialize.
  val dir = mozcDataDir.get().asFile
  val files = mozcDataFiles
  val baseUrl = "https://raw.githubusercontent.com/google/mozc/$mozcCommit/src/data/dictionary_oss"
  outputs.dir(dir)
  doLast {
    dir.mkdirs()
    for (f in files) {
      val out = dir.resolve(f)
      if (out.exists()) continue
      println("Downloading $f")
      val tmp = dir.resolve("$f.part")
      URI("$baseUrl/$f").toURL().openStream().use { inp ->
        tmp.outputStream().use { inp.copyTo(it) }
      }
      tmp.renameTo(out)
    }
  }
}

val genJaDictionary by tasks.registering(Exec::class) {
  val dataDir = mozcDataDir.get().asFile
  val outDir = layout.buildDirectory.dir("generated-assets/debug/dictionaries")
    .get().asFile
  dependsOn(downloadMozcDictionary)
  inputs.dir(dataDir)
  inputs.file(projectDir.resolve("gen_ja_dictionary.py"))
  outputs.dir(outDir)
  doFirst {
    println("\nGenerating the Japanese dictionary")
    outDir.mkdirs()
    // The license of the data must be distributed with it.
    dataDir.resolve("README.txt")
      .copyTo(outDir.resolve("ja.LICENSE.txt"), overwrite = true)
  }
  workingDir = projectDir
  commandLine("python", "gen_ja_dictionary.py", dataDir.absolutePath,
    outDir.resolve("ja.jadict").absolutePath)
}

tasks.matching { it.name == "mergeDebugAssets" }.configureEach {
  dependsOn(genJaDictionary)
}

// Keywords of the emojis in every language, for suggesting emojis from the
// typed words. Generated from the Unicode CLDR annotations, which are
// downloaded once into the build directory.
abstract class GenEmojiKeywords @Inject constructor(
    private val execOps: ExecOperations) : DefaultTask() {
  @get:InputFiles abstract val sources: ConfigurableFileCollection
  @get:Internal abstract val workDir: DirectoryProperty
  @get:OutputDirectory abstract val outputDir: DirectoryProperty

  @TaskAction fun generate() {
    val out = outputDir.get().asFile.resolve("emoji_keywords")
    out.deleteRecursively()
    execOps.exec {
      workingDir = this@GenEmojiKeywords.workDir.get().asFile
      commandLine("python3", "gen_emoji_keywords.py", out.absolutePath)
    }
  }
}

val genEmojiKeywords by tasks.registering(GenEmojiKeywords::class) {
  sources.from("gen_emoji_keywords.py", "res/raw/emojis.txt",
    "res/values/dictionaries.xml")
  workDir.set(layout.projectDirectory)
}

androidComponents {
  onVariants { variant ->
    variant.sources.assets?.addGeneratedSourceDirectory(genEmojiKeywords,
      GenEmojiKeywords::outputDir)
  }
}

tasks.withType(Test::class).configureEach {
  // The conversion tests use the generated Japanese dictionary.
  val jaDictionary = layout.buildDirectory
    .file("generated-assets/debug/dictionaries/ja.jadict").get().asFile
  if (System.getenv("JA_DICTIONARY") == null)
    environment("JA_DICTIONARY", jaDictionary.absolutePath)
  dependsOn(genJaDictionary)
  dependsOn(genLayoutsList, checkKeyboardLayouts, compileComposeSequences, genMethodXml)
}

val initDebugKeystore by tasks.registering(Exec::class) {
  doFirst { println("Initializing default debug keystore") }
  isEnabled = !file("debug.keystore").exists()
  // A shell script might be needed if this line requires input from the user
  commandLine("keytool", "-genkeypair", "-dname", "cn=d, ou=e, o=b, c=ug", "-alias", "debug", "-keypass", "debug0", "-keystore", "debug.keystore", "-keyalg", "rsa", "-storepass", "debug0", "-validity", "10000")
}

// latn_qwerty_us is used as a raw resource by the custom layout option.
val copyRawQwertyUS by tasks.registering(Copy::class) {
  from("srcs/layouts/latn_qwerty_us.xml")
  into("build/generated-resources/raw")
}

val copyLayoutDefinitions by tasks.registering(Copy::class) {
  from("srcs/layouts")
  include("*.xml")
  into("build/generated-resources/xml")
}

tasks.named("preBuild") {
  dependsOn(initDebugKeystore, copyRawQwertyUS, copyLayoutDefinitions)
  // 'mustRunAfter' defines ordering between tasks (which is required by
  // Gradle) but doesn't create a dependency. These rules update files that are
  // checked in the repository that don't need to be updated during regular
  // builds.
  mustRunAfter(genEmojis, genLayoutsList, compileComposeSequences, genMethodXml)
}
