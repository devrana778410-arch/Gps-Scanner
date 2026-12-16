import java.security.SecureRandom
import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

val localProps = Properties().apply {
    val propsFile = rootProject.file("local.properties")
    if (propsFile.exists()) propsFile.inputStream().use { load(it) }
}

val vtNativeGenDir = layout.buildDirectory.dir("generated/vt_native")

val generateNativeSecretsHeader by tasks.registering {
    val outFile = vtNativeGenDir.map { it.file("secrets_generated.h") }
    outputs.file(outFile)
    outputs.upToDateWhen { false }

    doLast {
        val dir = vtNativeGenDir.get().asFile
        dir.mkdirs()
        val rng = SecureRandom()
        val master = ByteArray(32).also { rng.nextBytes(it) }
        val partA = ByteArray(32).also { rng.nextBytes(it) }
        val partB = ByteArray(32) { j ->
            (master[j].toInt() xor partA[j].toInt() xor ((j * 0x5D + 0xA3) and 0xFF)).toByte()
        }
        val portMaskA = (rng.nextInt(0x7FFFFFFF) or 0x10421)
        val portMaskB = (rng.nextInt(0x7FFFFFFF) or 0x20843)

        val defaultUser = providers.gradleProperty("portalDefaultUser").orNull
            ?: System.getenv("PORTAL_DEFAULT_USER")
            ?: localProps.getProperty("portal.defaultUser", "")
        val defaultPass = providers.gradleProperty("portalDefaultPass").orNull
            ?: System.getenv("PORTAL_DEFAULT_PASS")
            ?: localProps.getProperty("portal.defaultPass", "")
        val expectedCertSha = (providers.gradleProperty("expectedCertSha256").orNull
            ?: System.getenv("EXPECTED_CERT_SHA256")
            ?: "97DA21625373D722CDCA75EC603E3EED6C745C6F0864303B9066CB9411508815")
            .uppercase()

        data class SecSpec(val name: String, val id: Int, val value: String)
        val entries = listOf(
            SecSpec("SEC_EXPECTED_CERT_SHA256", 1, expectedCertSha),
            SecSpec("SEC_VENDOR", 2, "TRAXINA"),
            SecSpec("SEC_DEFAULT_REG", 3, "GJ01AC0000"),
            SecSpec("SEC_HMAC_KEY", 4, "6ac1197229afb43f"),
            SecSpec("SEC_FW_VLTD", 5, "4.1.01"),
            SecSpec("SEC_FW_GPCB", 6, "4.0.27"),
            SecSpec("SEC_FW_CGM", 7, "1.3.1"),
            SecSpec("SEC_FW_PSDN", 8, "1.ONTC"),
            SecSpec("SEC_HDR_NRM", 9, "\$NRM"),
            SecSpec("SEC_HDR_NMP", 10, "\$NMP"),
            SecSpec("SEC_HDR_LGN", 11, "\$LGN"),
            SecSpec("SEC_HDR_HEL", 12, "\$HEL"),
            SecSpec("SEC_HDR_PVT", 13, "\$PVT"),
            SecSpec("SEC_HDR_EPB", 14, "\$EPB"),
            SecSpec("SEC_ID_ROADRPA", 15, "ROADRPA"),
            SecSpec("SEC_ID_PSDN", 16, "PSDN"),
            SecSpec("SEC_STR_AIS140", 17, "AIS140"),
            SecSpec("SEC_OP_AIRTEL_UPPER", 18, "AIRTEL"),
            SecSpec("SEC_OP_AIRTEL_CASE", 19, "Airtel"),
            SecSpec("SEC_OP_AIRTEL_LOWER", 20, "airtel"),
            SecSpec("SEC_CELL_CGM", 21, "14D0,E085,17,14D0,E086,13,14D0,C941,12,14CE,4BA0,00"),
            SecSpec("SEC_CELL_GPCB", 22, "16D5,56C5,56C2,16D5,14,5909,16D5,14,37CB,16D5,14,5980,16D5,14,0000"),
            SecSpec("SEC_CELL_PSDN", 23, "140c,ee1,ed8,140c,11,edd,140c,03,0000,0000,00,0000,0000,00,0000,00"),
            SecSpec("SEC_PSDN_TAIL", 24, "23_08_23_1_49._C_1_0_1_75,C8CE79AC*"),
            SecSpec("SEC_CELL_VLTD", 25, "20a8,6359,62b9,20a8,17,635a,20a8,15,6357,20a8,12,621a,20a8,11"),
            SecSpec("SEC_PORTAL_BASE_URL", 26, "https://navilap.com"),
            SecSpec("SEC_PORTAL_SIGNIN", 27, "/gps/v3/signin"),
            SecSpec("SEC_PORTAL_FLEET", 28, "/gps/ajax/v3/vehicle/list/detail"),
            SecSpec("SEC_PORTAL_CLIENTS", 29, "/gps/ajax/v3/client/list"),
            SecSpec("SEC_PORTAL_TRANSPORTERS", 30, "/gps/ajax/v3/transporter/company/list/"),
            SecSpec("SEC_PORTAL_DETAIL", 31, "/gps/ajax/v3/vehicle/detail/"),
            SecSpec("SEC_PORTAL_USER", 32, defaultUser),
            SecSpec("SEC_PORTAL_PASS", 33, defaultPass),
            SecSpec("SEC_UPDATER_API", 34, "https://api.github.com/repos/devrana778410-arch/Gps-Scanner/releases?per_page=20"),
            SecSpec("SEC_UPDATER_PREFIX", 35, "vtsim-build-"),
            SecSpec("SEC_HOST_PARIVAHAN", 100, "commonlayer.parivahan.gov.in"),
            SecSpec("SEC_HOST_DELHI", 101, "vltspvt.delhi.gov.in"),
            SecSpec("SEC_HOST_GPCB", 102, "103.234.162.31"),
            SecSpec("SEC_HOST_GM", 103, "27.109.4.187"),
            SecSpec("SEC_HOST_GAGAN", 104, "103.234.162.150"),
            SecSpec("SEC_HOST_MAHA", 105, "43.205.159.137")
        )

        data class PresetSpec(
            val id: Int,
            val profile: Int,
            val hostId: Int,
            val port: Int,
            val emergPort: Int,
            val useHmac: Boolean,
            val psdnUseNmp: Boolean
        )
        val presets = listOf(
            PresetSpec(0, 0, 100, 9031, 9032, true, false),
            PresetSpec(1, 0, 101, 9031, 9032, true, false),
            PresetSpec(2, 1, 102, 9999, 9999, false, false),
            PresetSpec(3, 1, 103, 5011, 5011, false, false),
            PresetSpec(4, 2, 104, 5001, 5001, true, false),
            PresetSpec(5, 2, 104, 5001, 5001, false, false),
            PresetSpec(6, 3, 104, 5012, 5012, false, true),
            PresetSpec(7, 3, 105, 17003, 17003, false, false),
            PresetSpec(8, 3, 105, 17003, 17003, false, true),
            PresetSpec(9, 3, 105, 17008, 17008, false, true)
        )

        fun fmtHex(arr: ByteArray): String =
            arr.joinToString(", ") { "0x%02Xu".format(it.toInt() and 0xFF) }

        val sb = StringBuilder()
        sb.append("#pragma once\n#include <cstdint>\n\n")
        sb.append("static constexpr int PORT_MASK_A = ${portMaskA};\n")
        sb.append("static constexpr int PORT_MASK_B = ${portMaskB};\n")
        sb.append("static const uint8_t K_PART_A[32] = { ${fmtHex(partA)} };\n")
        sb.append("static const uint8_t K_PART_B[32] = { ${fmtHex(partB)} };\n\n")

        entries.forEach { e ->
            sb.append("static constexpr int ${e.name} = ${e.id};\n")
        }
        sb.append("\nstruct SecretEntry { int id; uint8_t salt; uint16_t len; const uint8_t* data; };\n")

        val tableRows = mutableListOf<String>()
        for (e in entries) {
            val raw = e.value.toByteArray(Charsets.UTF_8)
            val salt = rng.nextInt(256)
            val enc = ByteArray(raw.size) { i ->
                val mask = (master[(i * 7 + e.id * 13) and 31].toInt() and 0xFF) xor ((i * 29 + salt) and 0xFF)
                ((raw[i].toInt() and 0xFF) xor mask).toByte()
            }
            val arrName = "S_DATA_${e.id}"
            val hexInit = if (enc.isEmpty()) "0x00u" else fmtHex(enc)
            sb.append("static const uint8_t $arrName[] = { $hexInit };\n")
            tableRows.add("{ ${e.id}, ${salt}u, ${raw.size}u, $arrName }")
        }

        sb.append("\nstatic const SecretEntry SECRET_TABLE[] = {\n    ")
        sb.append(tableRows.joinToString(",\n    "))
        sb.append("\n};\n\n")
        sb.append("inline const SecretEntry* find_secret_entry(int id) {\n")
        sb.append("    for (const auto& e : SECRET_TABLE) { if (e.id == id) return &e; }\n")
        sb.append("    return nullptr;\n}\n\n")

        sb.append("struct PresetEntry {\n    int preset_id; int profile; int host_sec_id; int port_enc; int emerg_port_enc; bool use_hmac; bool psdn_use_nmp;\n};\n")
        sb.append("static const PresetEntry PRESET_TABLE[] = {\n")
        for (p in presets) {
            val pEnc = p.port xor portMaskA xor (p.id * 0x9D)
            val eEnc = p.emergPort xor portMaskB xor (p.id * 0x137)
            sb.append("    { ${p.id}, ${p.profile}, ${p.hostId}, $pEnc, $eEnc, ${p.useHmac}, ${p.psdnUseNmp} },\n")
        }
        sb.append("};\n\n")
        sb.append("inline const PresetEntry* find_preset_entry(int preset_id) {\n")
        sb.append("    for (const auto& p : PRESET_TABLE) { if (p.preset_id == preset_id) return &p; }\n")
        sb.append("    return nullptr;\n}\n")

        outFile.get().asFile.writeText(sb.toString(), Charsets.UTF_8)
    }
}

android {
    namespace = "com.devrana.gpsscanner"
    compileSdk = 35
    ndkVersion = "27.3.13750724"

    defaultConfig {
        applicationId = "com.vandetrack.ais140"
        minSdk = 24
        targetSdk = 35
        val ciVersionCode = providers.gradleProperty("appVersionCode").orNull?.toIntOrNull() ?: 1
        versionCode = ciVersionCode
        versionName = "1.0.$ciVersionCode"

        ndk {
            abiFilters += listOf("arm64-v8a", "armeabi-v7a")
        }
        externalNativeBuild {
            cmake {
                arguments += "-DVT_NATIVE_GEN_DIR=${vtNativeGenDir.get().asFile.absolutePath.replace("\\", "/")}"
            }
        }

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    externalNativeBuild {
        cmake {
            path = file("src/main/cpp/CMakeLists.txt")
            version = "3.22.1"
        }
    }

    buildTypes {
        debug {
            externalNativeBuild {
                cmake {
                    cppFlags += "-DVT_DEBUG_BUILD=1"
                }
            }
        }
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    packaging {
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
        }
    }
}

tasks.named("preBuild").configure {
    dependsOn(generateNativeSecretsHeader)
}
tasks.matching { it.name.startsWith("configureCMake") || it.name.startsWith("buildCMake") }.configureEach {
    dependsOn(generateNativeSecretsHeader)
}

kotlin {
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
    }
}

dependencies {
    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.activity:activity-compose:1.10.1")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.10.0")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.10.0")

    implementation(platform("androidx.compose:compose-bom:2026.06.01"))
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-graphics")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")

    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.10.2")

    testImplementation("junit:junit:4.13.2")
    debugImplementation("androidx.compose.ui:ui-tooling")
}
