package scoops

import java.io.File
import java.nio.file.Files

fun tempDir(prefix: String = "scoops-test"): File = Files.createTempDirectory(prefix).toFile().canonicalFile

/** A gradlew pair that prints task lines (for the scan) and echoes each argument as `ARG[<arg>]`. */
fun writeFakeGradlew(root: File, taskLines: List<String>) {
    val sh = File(root, "gradlew")
    sh.writeText(
        buildString {
            append("#!/bin/sh\n")
            for (t in taskLines) append("echo \"$t\"\n")
            append("for a in \"\$@\"; do echo \"ARG[\$a]\"; done\n")
        }
    )
    sh.setExecutable(true)
    File(root, "gradlew.bat").writeText(
        buildString {
            append("@echo off\r\n")
            for (t in taskLines) append("echo $t\r\n")
            append(":loop\r\nif \"%~1\"==\"\" goto end\r\necho ARG[%~1]\r\nshift\r\ngoto loop\r\n:end\r\n")
        }
    )
}

val SAMPLE_TASK_LINES = listOf(
    "assembleBrandDERelease - Assembles main output for brandDERelease.",
    "assembleBrandUKRelease - Assembles main output for brandUKRelease.",
    "bundleBrandUKRelease - Assemble bundles for brandUKRelease.",
    "assembleBrandUKDebug - Assembles main output for brandUKDebug.",
)

/** A fake Android project in [root] with `app/`, `scoops.properties` and a fake gradlew. */
fun fakeProject(
    root: File = File(tempDir(), "My Project"),
    scoopsProperties: String = "module=app\nbrandUK.alias=brand_uk\nbrandDE.alias=brand_de\n",
    taskLines: List<String> = SAMPLE_TASK_LINES,
): File {
    root.mkdirs()
    File(root, "app").mkdirs()
    File(root, CONFIG_FILE).writeText(scoopsProperties)
    writeFakeGradlew(root, taskLines)
    return root
}

fun keytool(): File {
    val bin = File(System.getProperty("java.home"), "bin")
    return File(bin, if (isWindows) "keytool.exe" else "keytool")
}

/** Creates a keystore with [keytool]. [keyPass] defaults to the store password. */
fun createKeystore(
    file: File,
    alias: String,
    storePass: String,
    keyPass: String = storePass,
    type: String = "PKCS12",
    validityDays: Int = 3650,
) {
    file.parentFile.mkdirs()
    val cmd = listOf(
        keytool().path, "-genkeypair", "-keystore", file.path, "-storetype", type,
        "-alias", alias, "-keyalg", "RSA", "-keysize", "2048", "-validity", validityDays.toString(),
        "-storepass", storePass, "-keypass", keyPass, "-dname", "CN=Scoops Test",
    )
    val p = ProcessBuilder(cmd).redirectErrorStream(true).start()
    val out = p.inputStream.bufferedReader().readText()
    check(p.waitFor() == 0) { "keytool failed: $out" }
}

/** brandUK builds an APK; brandDE fails. Both scripts also answer the flavor scan. */
fun writeBuildingGradlew(root: File) {
    File(root, "gradlew").apply {
        writeText(
            """
            #!/bin/sh
            echo "assembleBrandUKRelease - x"
            echo "assembleBrandDERelease - x"
            case "${'$'}1" in *:tasks) exit 0;; esac
            mkdir -p app/build/outputs/apk/brandUK/release
            echo apk > app/build/outputs/apk/brandUK/release/app-brandUK-release.apk
            echo "> Task :app:assembleBrandUKRelease"
            echo "> Task :app:packageBrandDERelease FAILED"
            echo "signing used pass-de-123"
            exit 1
            """.trimIndent() + "\n"
        )
        setExecutable(true)
    }
    File(root, "gradlew.bat").writeText(
        listOf(
            "@echo off",
            "echo assembleBrandUKRelease - x",
            "echo assembleBrandDERelease - x",
            "if \"%~1\"==\":app:tasks\" exit /b 0",
            "mkdir app\\build\\outputs\\apk\\brandUK\\release 2>nul",
            "echo apk> app\\build\\outputs\\apk\\brandUK\\release\\app-brandUK-release.apk",
            "echo ^> Task :app:assembleBrandUKRelease",
            "echo ^> Task :app:packageBrandDERelease FAILED",
            "echo signing used pass-de-123",
            "exit /b 1",
        ).joinToString("\r\n", postfix = "\r\n")
    )
}


/** A project with keystores for brandUK and brandDE, an SDK folder and [writeBuildingGradlew]. */
fun buildableProject(): File {
    val root = fakeProject(File(tempDir(), "Build Project"))
    val sdk = tempDir("sdk")
    File(root, "local.properties").writeText("sdk.dir=${sdk.path.replace("\\", "\\\\").replace(":", "\\:")}\n")
    createKeystore(File(root, "keys/uk.p12"), "brand_uk", "pass-uk-123")
    createKeystore(File(root, "keys/de.p12"), "brand_de", "pass-de-123")
    File(root, KEYSTORES_FILE).writeText(
        "brandUK.storeFile=../keys/uk.p12\nbrandUK.password=pass-uk-123\n" +
            "brandDE.storeFile=../keys/de.p12\nbrandDE.password=pass-de-123\n"
    )
    writeBuildingGradlew(root)
    return root
}
