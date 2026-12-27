package dev.tidebox.app.ui.settings

/** The source code of this app. */
const val SOURCE_URL = "https://github.com/tidebox/tidebox-android"

/**
 * Something the app is made with. [texts] are files in `assets/licenses`,
 * shown one after the other: a notice the license asks to pass on comes
 * before the license.
 */
class Component(val name: String, val by: String, val license: String, val kind: Kind, vararg val texts: String) {
    enum class Kind { APP, LIBRARY, OTHER }
}

private const val APACHE = "Apache-2.0.txt"

private fun library(name: String, by: String, license: String = "Apache 2.0", vararg texts: String = arrayOf(APACHE)) =
    Component(name, by, license, Component.Kind.LIBRARY, *texts)

/**
 * Everything inside the APK, with its license. A new dependency gets its
 * line here (CONTRIBUTING.md); `./gradlew :app:dependencies --configuration
 * storeReleaseRuntimeClasspath` lists what is shipped.
 */
val COMPONENTS: List<Component> = listOf(
    Component("Tidebox", "The Tidebox authors", "AGPL 3.0", Component.Kind.APP, "AGPL-3.0.txt"),
    library("Accompanist", "Google"),
    library("AndroidX, Jetpack Compose, Media3, CameraX", "The Android Open Source Project"),
    library("AutoValue, Dagger, Error Prone, J2ObjC, JSR 305", "Google"),
    library("Checker Framework", "The Checker Framework developers", "MIT", "CheckerFramework-MIT.txt"),
    library("Coil", "Coil Contributors"),
    library("Compose Multiplatform", "JetBrains"),
    library("Guava", "The Guava Authors"),
    library("Jakarta Dependency Injection, javax.inject", "Eclipse Foundation, The JSR-330 Expert Group", "Apache 2.0", "Jakarta-Inject-NOTICE.txt", APACHE),
    library("JSpecify", "The JSpecify Authors"),
    library("Kotlin, coroutines, serialization", "JetBrains and Kotlin contributors"),
    library("libyuv", "The LibYuv Project Authors", "BSD 3-Clause", "libyuv-BSD-3-Clause.txt"),
    library("Material Icons", "Google"),
    library("MultiTouchController", "Luke Hutchison, part of osmdroid", "MIT", "MultiTouchController-MIT.txt"),
    library("OkHttp, Okio, Retrofit", "Square"),
    library("osmdroid", "osmdroid contributors"),
    library("Protocol Buffers", "Google", "BSD 3-Clause", "Protobuf-BSD-3-Clause.txt"),
    library("ZXing", "ZXing authors"),
    Component("OpenStreetMap", "OpenStreetMap contributors", "ODbL 1.0", Component.Kind.OTHER, "OpenStreetMap-ODbL.txt"),
    Component("Outfit", "The Outfit Project Authors", "OFL 1.1", Component.Kind.OTHER, "Outfit-OFL.txt"),
    Component("Public Suffix List", "Mozilla", "MPL 2.0", Component.Kind.OTHER, "PublicSuffixList-MPL-2.0.txt"),
)

/**
 * License files break their lines at some 70 columns, which a phone would
 * break again in odd places. This joins them back into paragraphs: a line
 * goes on in the next one unless it ended early, so that the next word would
 * have fit, or a list item follows.
 */
fun licenseParagraphs(text: String): List<String> {
    val out = mutableListOf<String>()
    var open = false
    var lastLength = 0
    for (raw in text.lines()) {
        val line = raw.trim().trimStart('#', ' ')
        if (line.isEmpty() || line.all { it == '-' || it == '=' }) {
            open = false
            continue
        }
        val firstWord = line.substringBefore(' ')
        val wrapped = open && firstWord != "*" && lastLength + 1 + firstWord.length > 60
        if (wrapped) out[out.lastIndex] = out.last() + " " + line else out += line
        open = true
        lastLength = line.length
    }
    return out
}
