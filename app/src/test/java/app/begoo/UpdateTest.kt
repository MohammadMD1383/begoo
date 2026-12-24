package app.begoo

import androidx.test.core.app.ApplicationProvider
import app.begoo.engine.ActiveComponents
import app.begoo.engine.Components
import app.begoo.engine.RecognizerEvent
import app.begoo.engine.Version
import app.begoo.update.Download
import app.begoo.update.HuggingFace
import app.begoo.update.ModelRelease
import app.begoo.update.ProjectReleases
import app.begoo.update.Updater
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.security.KeyPairGenerator
import java.security.Signature

@RunWith(RobolectricTestRunner::class)
@Config(application = android.app.Application::class, sdk = [36])
class UpdateTest {
    private val shaA = "a".repeat(64)
    private val shaB = "b".repeat(64)

    @Test fun `versions are ordered part by part`() {
        fun v(s: String) = Version.parse(s)!!
        assertTrue(v("1.10") > v("1.9"))
        assertTrue(v("2") > v("1.9.9"))
        assertEquals(0, v("1.6").compareTo(v("1.6.0")))
        assertNull(Version.parse("1.6-beta"))
        assertNull(Version.parse(""))
    }

    @Test fun `the newest plain release wins over exports and other models`() {
        val found = HuggingFace.newest(
            """[{"id":"Reza2kn/Shenava-Rizeh-v1.6-sherpa-onnx"},{"id":"Reza2kn/Shenava-Rizeh-v1.6"},{"id":"Reza2kn/Shenava-Rizeh-v1.10"},
               {"id":"Reza2kn/Shenava-Rizeh-v1.10-CoreML-fp16"},{"id":"Reza2kn/Shenava-v9.0"},{"id":"Evil/Shenava-Rizeh-v99"}]""",
        )
        assertEquals("Reza2kn/Shenava-Rizeh-v1.10", found?.first)
        assertNull(HuggingFace.newest("[]"))
    }

    @Test fun `the model file is found by type`() {
        val file = HuggingFace.modelFile(
            """[{"type":"file","oid":"1","size":12,"path":"README.md"},
               {"type":"file","oid":"2","size":990000000,"path":"lm.bin","lfs":{"oid":"$shaA","size":990000000,"pointerSize":134}},
               {"type":"file","oid":"3","size":34619127,"path":"shenava-rizeh-v1.7.tzf","lfs":{"oid":"$shaB","size":34619127,"pointerSize":133}}]""",
        )!!
        assertEquals("shenava-rizeh-v1.7.tzf", file.path)
        assertEquals(34619127, file.size)
        assertEquals(shaB, file.sha256)
    }

    @Test fun `a replaced file of the same version counts as new`() {
        fun release(version: String, sha: String) = ModelRelease(Version.parse(version)!!, Download("https://x/y", 1, sha))
        val active = ActiveComponents(Components.builtInEngine, Components.builtInModel)
        assertFalse(Updater.isNewer(release(BuildConfig.MODEL_VERSION, BuildConfig.MODEL_SHA256), active))
        assertTrue(Updater.isNewer(release(BuildConfig.MODEL_VERSION, shaA), active))
        assertTrue(Updater.isNewer(release("99.0", shaA), active))
        assertFalse(Updater.isNewer(release("1.0", shaA), active))
    }

    @Test fun `manifest is read, and only over https`() {
        val m = ProjectReleases.parse(
            """{"schema":1,"engine":{"build":2027010101,"bridgeAbi":1,"files":{"arm64-v8a":{"file":"e.so","size":5,"sha256":"$shaA"}}},
               "model":{"version":"1.7","file":"m.tzf","size":7,"sha256":"$shaB"},"app":{"versionCode":2,"versionName":"1.1","url":"https://x"}}""",
            "https://github.com/a/b/releases/download/components",
        )
        assertEquals("https://github.com/a/b/releases/download/components/e.so", m.engine!!.downloads.getValue("arm64-v8a").url)
        assertEquals("1.7", m.model!!.version.toString())
        assertEquals(2, m.app!!.versionCode)
        assertThrows(IllegalArgumentException::class.java) { Download("http://x", 1, shaA) }
        assertThrows(IllegalArgumentException::class.java) { Download("https://x", 1, "nope") }
    }

    @Test fun `only the right key signs a manifest`() {
        val generator = KeyPairGenerator.getInstance("RSA").apply { initialize(2048) }
        val ours = generator.generateKeyPair()
        val body = "{}".encodeToByteArray()
        val signature = Signature.getInstance("SHA256withRSA").run { initSign(ours.private); update(body); sign() }
        assertTrue(ProjectReleases.verify(ours.public, body, signature))
        assertFalse(ProjectReleases.verify(generator.generateKeyPair().public, body, signature))
        assertFalse(ProjectReleases.verify(ours.public, "{ }".encodeToByteArray(), signature))
        assertFalse(ProjectReleases.verify(ours.public, body, byteArrayOf(1, 2)))
    }

    @Test fun `a failing download is put aside and the built-in one returns`() {
        val components = Components(ApplicationProvider.getApplicationContext())
        assertTrue(components.active().model.builtIn)
        val file = components.fileFor(shaA, "model.tzf").apply { parentFile!!.mkdirs(); writeText("x") }
        components.activateModel(Version.parse("99.0")!!, shaA, file)
        assertEquals("99.0", components.active().model.version.toString())
        assertFalse(components.isRejected(shaA))

        assertTrue(components.rejectDownloaded())
        assertTrue(components.active().model.builtIn)
        assertTrue(components.isRejected(shaA))
        assertFalse("nothing left to put aside", components.rejectDownloaded())

        val engine = components.fileFor(shaB, "libbegoo_engine.so").apply { parentFile!!.mkdirs(); writeText("x") }
        components.activateEngine(BuildConfig.ENGINE_BUILD + 1, shaB, engine)
        assertFalse("a newer engine may cope with it", components.isRejected(shaA))
        components.clean()
        assertFalse(file.exists())
        assertTrue(engine.exists())
    }

    @Test fun `the test recording is judged by its words`() {
        val expected = "سلام، امروز هوا خیلی خوب است."
        assertEquals(1f, Updater.similarity("سلام امروز هوا خیلی خوب است", expected))
        assertTrue(Updater.similarity("سلام امروز هوا خیلی خوبه", expected) < 0.7f)
        assertEquals(0f, Updater.similarity("", expected))
    }

    @Test fun `recognizer events become text`() {
        val events = RecognizerEvent.parse(
            """[{"type":"commit","words":[{"text":"سلام","start":0.1,"end":0.4},{"text":"دنیا.","start":0.5,"end":0.9}]},
               {"type":"eou","at":1.0,"p":0.9},{"type":"partial","open":[{"text":"چه","start":1,"end":2}],"tail":[{"text":"خبر...","start":2,"end":3}]},
               {"type":"something-new"},{"type":"replace","words":[{"text":"a"},{"text":"\n","join":true},{"text":"b"}]}]""",
        )
        assertEquals(
            listOf(RecognizerEvent.Commit("سلام دنیا."), RecognizerEvent.Partial("چه خبر"), RecognizerEvent.Replace("a\nb")), events,
        )
    }
}
