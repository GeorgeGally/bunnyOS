import javax.xml.parsers.DocumentBuilderFactory
import javax.xml.transform.TransformerFactory
import javax.xml.transform.dom.DOMSource
import javax.xml.transform.stream.StreamResult
import org.w3c.dom.Element

plugins {
    id("com.android.application")
}

val faceRes = rootProject.file("watchface/src/main/res")

/**
 * The face as Watch Face Push takes it: it is checked against the letter of the Watch Face Format, where an option holds
 * exactly one thing, while the watch itself draws every thing in it. So the things of an option go in one group.
 */
val strictFace = tasks.register("strictFace") {
    val source = faceRes
    val out = layout.buildDirectory.dir("generated/strictFace")
    inputs.dir(source)
    outputs.dir(out)
    doLast {
        val to = out.get().asFile
        to.deleteRecursively()
        source.copyRecursively(to)
        val file = to.resolve("raw/watchface.xml")
        val xml = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(file)
        fun childrenOf(e: Element) = (0 until e.childNodes.length).map(e.childNodes::item).filterIsInstance<Element>()
        fun strict(e: Element, width: String, height: String) {
            val w = e.getAttribute("width").ifEmpty { width }
            val h = e.getAttribute("height").ifEmpty { height }
            val inside = childrenOf(e)
            inside.forEach { strict(it, w, h) }
            val option = (e.tagName == "Complication" && inside.any { it.tagName == "ListConfiguration" }) || e.tagName == "Compare" || e.tagName == "Default" ||
                (e.tagName == "ListOption" && (e.parentNode.parentNode as Element).tagName != "UserConfigurations")
            if (!option || (inside.size == 1 && inside[0].tagName != "ListConfiguration")) return
            val group = xml.createElement("Group")
            mapOf("name" to "all", "x" to "0", "y" to "0", "width" to w, "height" to h).forEach(group::setAttribute)
            inside.forEach(group::appendChild)
            e.appendChild(group)
        }
        strict(xml.documentElement, "450", "450")
        TransformerFactory.newInstance().newTransformer().transform(DOMSource(xml), StreamResult(file))
    }
}
tasks.matching { it.name == "preBuild" }.configureEach { dependsOn(strictFace) }

// The :watchface face again, under the only name Watch Face Push takes from bunnyOS ("<app>.watchfacepush.<face>").
// It is never installed by hand: the app carries it and puts it on the watch itself (faces/FacePush.kt).
android {
    namespace = "com.bunnyos.watchfacepush.clock"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.bunnyos.watchfacepush.clock"
        minSdk = 33
        targetSdk = 35
        versionCode = 1
        versionName = "0.1.0"
    }

    sourceSets["main"].res.setSrcDirs(listOf(layout.buildDirectory.dir("generated/strictFace").get().asFile))

    buildTypes {
        release {
            isMinifyEnabled = true // leaves no classes.dex: a pushed face may hold no code at all
            isShrinkResources = false
            vcsInfo.include = false // the same face is the same file after any commit, so the watch is not given it again
            signingConfig = signingConfigs.getByName("debug")
        }
    }
}
