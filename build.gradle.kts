import org.jetbrains.compose.desktop.application.dsl.TargetFormat
import java.awt.BasicStroke
import java.awt.Color
import java.awt.RenderingHints
import java.awt.geom.Ellipse2D
import java.awt.geom.Path2D
import java.awt.geom.RoundRectangle2D
import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import javax.imageio.ImageIO

plugins {
    kotlin("jvm") version "2.3.21"
    kotlin("plugin.compose") version "2.3.21"
    // Compose Multiplatform 1.12.2 ships material3 1.12.0-alpha03 (see its release notes). Keep the pair together.
    id("org.jetbrains.compose") version "1.12.2"
    // Compose 1.12.2 brings Hot Reload 1.2.0, which calls the deprecated Configuration.setVisible (removed in
    // Gradle 11). 1.3.0 does not. Drop this line once a Compose release ships 1.3.0 or later itself.
    id("org.jetbrains.compose.hot-reload") version "1.3.0"
}

// The one version source. Keep it MAJOR.MINOR.BUILD: MSI accepts nothing else.
version = "1.1.0"

repositories {
    mavenCentral()
    google()
}

dependencies {
    implementation(compose.desktop.currentOs)
    implementation("org.jetbrains.compose.material3:material3:1.12.0-alpha03")
    // The small core set (Icons.Default.*). Frozen at 1.7.3 upstream but still the supported artifact;
    // material-icons-extended is ~35 MB and would bloat the installers.
    implementation("org.jetbrains.compose.material:material-icons-core:1.7.3")
    testImplementation(kotlin("test"))
}

kotlin {
    jvmToolchain(17)
}

tasks.processResources {
    mustRunAfter("drawPlaceholderIcon", "generateIcons")
    val v = project.version.toString()
    inputs.property("version", v)
    from("icons/scoops.png") {
        into("scoops")
        rename { "icon.png" }
    }
    doLast {
        val f = destinationDir.resolve("scoops/version.properties")
        f.parentFile.mkdirs()
        f.writeText("version=$v\n")
    }
}

tasks.test {
    useJUnitPlatform()
    for (name in listOf("scoops.preview.project", "scoops.preview.out")) {
        System.getProperty(name)?.let { systemProperty(name, it) }
    }
}

// ---------------------------------------------------------------- CLI distribution
// The `application` plugin is not used: its `run` task clashes with Compose's `run`.
// The CLI only needs the Kotlin standard library, not Compose or its native Skia libraries, so it gets
// its own small classpath: that keeps the zip small and the same for every OS.

val cliRuntime: Configuration = configurations.create("cliRuntime") {
    isCanBeConsumed = false
    isCanBeResolved = true
}

dependencies {
    add(cliRuntime.name, kotlin("stdlib"))
}

val cliStartScripts = tasks.register<CreateStartScripts>("cliStartScripts") {
    applicationName = "scoops"
    mainClass.set("scoops.MainKt")
    outputDir = layout.buildDirectory.dir("cli-scripts").get().asFile
    classpath = files(tasks.jar) + cliRuntime
}

val installCli = tasks.register<Sync>("installCli") {
    group = "distribution"
    description = "Installs the scoops command-line tool into build/install/scoops."
    into(layout.buildDirectory.dir("install/scoops"))
    from(cliStartScripts) {
        into("bin")
        filePermissions { unix("rwxr-xr-x") }
    }
    from(tasks.jar) { into("lib") }
    from(cliRuntime) { into("lib") }
}

tasks.register<Zip>("cliZip") {
    group = "distribution"
    description = "Zips the command-line tool. It runs on the machine's Java, so one zip serves every OS."
    archiveFileName = "scoops-cli-${project.version}.zip"
    destinationDirectory = layout.buildDirectory.dir("distributions")
    from(installCli) {
        into("scoops")
        filesMatching("**/bin/*") { permissions { unix("rwxr-xr-x") } }
    }
}

// ---------------------------------------------------------------- Desktop app packaging

fun prop(name: String): String? = providers.gradleProperty(name).orNull?.takeIf { it.isNotBlank() }

val macSigningIdentity = prop("scoops.mac.signingIdentity")
val isMacHost = System.getProperty("os.name").lowercase().startsWith("mac")

val jdk17Home = javaToolchains.launcherFor {
    languageVersion = JavaLanguageVersion.of(17)
}.map { it.metadata.installationPath.asFile.absolutePath }

compose.desktop {
    application {
        mainClass = "scoops.AppKt"
        // Package with the JDK 17 toolchain, whatever JDK runs Gradle.
        javaHome = jdk17Home.get()

        nativeDistributions {
            targetFormats(TargetFormat.Dmg, TargetFormat.Msi)
            packageName = "Scoops"
            packageVersion = project.version.toString()
            description = "Builds many signed Android release flavors in one Gradle run"
            vendor = "Ravnwake"
            // No licenseFile: it adds an "Agree" step to the DMG and the MSI. MIT needs no click-through;
            // LICENSE is in the repo and the About dialog names the license.
            // java.net.http: update check. jdk.charsets: Windows console charsets (cp437, cp850...).
            // jdk.crypto.ec: EC keys in keystores on JDK 17.
            modules("java.desktop", "java.instrument", "jdk.unsupported", "jdk.crypto.ec", "java.net.http", "jdk.charsets")

            macOS {
                bundleID = "com.ravnwake.scoops"
                iconFile.set(project.file("icons/scoops.icns"))
                if (macSigningIdentity != null) {
                    signing {
                        sign.set(true)
                        identity.set(macSigningIdentity)
                    }
                    notarization {
                        appleID.set(prop("scoops.mac.notarization.appleId"))
                        password.set(prop("scoops.mac.notarization.password"))
                        teamID.set(prop("scoops.mac.notarization.teamId"))
                    }
                    entitlementsFile.set(project.file("packaging/macos/entitlements.plist"))
                    runtimeEntitlementsFile.set(project.file("packaging/macos/runtime-entitlements.plist"))
                }
            }
            windows {
                menuGroup = "Scoops"
                shortcut = true
                dirChooser = true
                // Never change this: it lets new MSIs upgrade old installs.
                upgradeUuid = "97344b1a-d0c3-4821-857a-c965d8163f98"
                iconFile.set(project.file("icons/scoops.ico"))
            }
            linux {
                iconFile.set(project.file("icons/scoops.png"))
            }
        }
    }
}

// Ad-hoc signing when there is no Developer ID: Apple Silicon refuses unsigned code, and an ad-hoc
// signature avoids the "app is damaged" message. Signed before the DMG is made from the app image.
tasks.matching { it.name == "createDistributable" }.configureEach {
    val appDir = layout.buildDirectory.dir("compose/binaries/main/app/Scoops.app")
    val adHoc = isMacHost && macSigningIdentity == null
    doLast {
        if (adHoc) {
            val app = appDir.get().asFile
            val p = ProcessBuilder("codesign", "--force", "--deep", "--sign", "-", app.absolutePath)
                .inheritIO().start()
            check(p.waitFor() == 0) { "codesign (ad-hoc) failed for $app" }
        }
    }
}

tasks.register("renameDmg") {
    group = "distribution"
    description = "Appends the CPU (arm64 or x64) to the DMG name. Run after packageDmg."
    mustRunAfter("packageDmg")
    val dmgDir = layout.buildDirectory.dir("compose/binaries/main/dmg")
    val v = project.version.toString()
    val arch = when (System.getProperty("os.arch")) {
        "aarch64", "arm64" -> "arm64"
        "x86_64", "amd64" -> "x64"
        else -> System.getProperty("os.arch")
    }
    doLast {
        val dir = dmgDir.get().asFile
        val src = dir.resolve("Scoops-$v.dmg")
        val dst = dir.resolve("Scoops-$v-$arch.dmg")
        if (src.exists()) {
            dst.delete()
            check(src.renameTo(dst)) { "could not rename $src" }
        }
        check(dst.exists()) { "no DMG found in $dir. Run packageDmg first." }
        println("DMG: $dst")
    }
}

// ---------------------------------------------------------------- Icons
// Placeholder until a designed icon exists. To replace it: drop a new 1024x1024 icons/scoops.png in
// and run `generateIcons`. Both .ico and .icns can hold PNG data, so no Mac-only tool is needed.

fun pngBytes(img: BufferedImage): ByteArray =
    ByteArrayOutputStream().also { ImageIO.write(img, "png", it) }.toByteArray()

fun scaled(src: BufferedImage, size: Int): BufferedImage {
    var cur = src
    // Halve step by step for a clean result at small sizes.
    while (cur.width / 2 >= size) {
        val next = BufferedImage(cur.width / 2, cur.height / 2, BufferedImage.TYPE_INT_ARGB)
        val g = next.createGraphics()
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC)
        g.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY)
        g.drawImage(cur, 0, 0, next.width, next.height, null)
        g.dispose()
        cur = next
    }
    if (cur.width == size) return cur
    val out = BufferedImage(size, size, BufferedImage.TYPE_INT_ARGB)
    val g = out.createGraphics()
    g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC)
    g.drawImage(cur, 0, 0, size, size, null)
    g.dispose()
    return out
}

tasks.register("drawPlaceholderIcon") {
    group = "icons"
    description = "Draws the placeholder icons/scoops.png (1024x1024)."
    val out = layout.projectDirectory.file("icons/scoops.png")
    outputs.file(out)
    doLast {
        val s = 1024
        val img = BufferedImage(s, s, BufferedImage.TYPE_INT_ARGB)
        val g = img.createGraphics()
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON)
        g.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE)
        // Indigo rounded square.
        g.color = Color(0x39, 0x49, 0xAB)
        g.fill(RoundRectangle2D.Double(64.0, 64.0, 896.0, 896.0, 220.0, 220.0))
        // Amber cone.
        val cone = Path2D.Double().apply {
            moveTo(336.0, 560.0); lineTo(688.0, 560.0); lineTo(512.0, 900.0); closePath()
        }
        g.color = Color(0xFF, 0xB3, 0x00)
        g.fill(cone)
        // Waffle lines, clipped to the cone.
        g.clip = cone
        g.color = Color(0xC7, 0x86, 0x00)
        g.stroke = BasicStroke(14f)
        for (i in -6..6) {
            val x = 512.0 + i * 70
            g.drawLine((x - 360).toInt(), 560, (x + 0).toInt(), 920)
            g.drawLine((x + 360).toInt(), 560, (x + 0).toInt(), 920)
        }
        g.clip = null
        // White scoop: a ball with a scalloped rim resting on the cone.
        g.color = Color.WHITE
        g.fill(Ellipse2D.Double(512.0 - 205, 210.0, 410.0, 380.0))
        val bumps = 5
        val r = 46.0
        for (i in 0 until bumps) {
            val cx = 330.0 + i * (364.0 / (bumps - 1))
            g.fill(Ellipse2D.Double(cx - r, 560.0 - r, 2 * r, 2 * r))
        }
        g.fillRect(360, 520, 304, 40)
        g.dispose()
        val f = out.asFile
        f.parentFile.mkdirs()
        ImageIO.write(img, "png", f)
        println("Wrote $f")
    }
}

tasks.register("generateIcons") {
    group = "icons"
    description = "Builds icons/scoops.ico and icons/scoops.icns from icons/scoops.png."
    mustRunAfter("drawPlaceholderIcon")
    val dir = layout.projectDirectory.dir("icons")
    inputs.file(dir.file("scoops.png"))
    outputs.files(dir.file("scoops.ico"), dir.file("scoops.icns"))
    doLast {
        val src = ImageIO.read(dir.file("scoops.png").asFile)
            ?: error("icons/scoops.png is not a readable PNG")
        val master = if (src.width == 1024 && src.height == 1024) src else scaled(src, 1024)

        // ICO: PNG entries 16-256 px.
        val icoSizes = listOf(16, 24, 32, 48, 64, 128, 256)
        val icoPngs = icoSizes.map { pngBytes(scaled(master, it)) }
        val headerSize = 6 + 16 * icoSizes.size
        val ico = ByteBuffer.allocate(headerSize + icoPngs.sumOf { it.size }).order(ByteOrder.LITTLE_ENDIAN)
        ico.putShort(0).putShort(1).putShort(icoSizes.size.toShort())
        var offset = headerSize
        icoSizes.forEachIndexed { i, size ->
            val b = if (size >= 256) 0 else size
            ico.put(b.toByte()).put(b.toByte()).put(0).put(0)
            ico.putShort(1).putShort(32)
            ico.putInt(icoPngs[i].size).putInt(offset)
            offset += icoPngs[i].size
        }
        icoPngs.forEach { ico.put(it) }
        dir.file("scoops.ico").asFile.writeBytes(ico.array())

        // ICNS: ic07 128, ic08 256, ic09 512, ic10 1024 (all PNG).
        val chunks = listOf("ic07" to 128, "ic08" to 256, "ic09" to 512, "ic10" to 1024)
            .map { (type, size) -> type to pngBytes(scaled(master, size)) }
        val total = 8 + chunks.sumOf { 8 + it.second.size }
        val icns = ByteBuffer.allocate(total).order(ByteOrder.BIG_ENDIAN)
        icns.put("icns".toByteArray(Charsets.US_ASCII)).putInt(total)
        chunks.forEach { (type, data) ->
            icns.put(type.toByteArray(Charsets.US_ASCII)).putInt(8 + data.size).put(data)
        }
        dir.file("scoops.icns").asFile.writeBytes(icns.array())
        println("Wrote scoops.ico and scoops.icns")
    }
}
