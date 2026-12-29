package ro.iulian.smartworkout

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import ro.iulian.smartworkout.data.Gpx
import ro.iulian.smartworkout.data.MotionLog
import ro.iulian.smartworkout.data.WorkoutStore
import ro.iulian.smartworkout.domain.Exercise
import ro.iulian.smartworkout.domain.TrackPoint
import ro.iulian.smartworkout.domain.WorkoutSet
import java.io.File
import java.nio.file.Files

class WorkoutStoreTest {
    private val root = Files.createTempDirectory("sw").toFile()
    private val store = WorkoutStore(root)

    @After fun clean() { root.deleteRecursively() }

    private fun p(i: Int) = TrackPoint(1000L * i, 28.4 + i * 3 / 111_195.0, -16.5, 5.0, 3.0, 100.0, null)

    @Test fun roundTrip() {
        val id = store.create(1000)
        assertEquals(id, store.unfinished()?.id)
        (1..100).forEach { store.appendPoint(id, p(it)) }
        store.appendBreak(id)
        (200..300).forEach { store.appendPoint(id, p(it)) }
        store.appendSet(id, WorkoutSet(Exercise.PULL_UPS, "Tracțiuni", 101_000, 130_000, 7, 8))
        store.appendSet(id, WorkoutSet(Exercise.OTHER, "Dips, lent\n", 140_000, 150_000, null, 12))
        store.finish(id, 300_000)

        val w = store.load(id)!!
        assertEquals(2, w.segments.size)
        assertEquals(7, w.sets[0].detected)
        assertEquals(8, w.sets[0].count)
        assertEquals("Dips  lent", w.sets[1].name)
        assertNull(w.sets[1].detected)
        assertEquals(597.0, w.meta.stats.distanceM, 8.0)
        assertNull(store.unfinished())
        assertTrue(store.delete(id))
        assertTrue(store.list().isEmpty())
    }

    @Test fun halfWrittenLineIsSkipped() {
        val id = store.create(0)
        store.appendPoint(id, p(1))
        File(store.dir(id), "track.csv").appendText("2000,28.4")
        assertEquals(1, store.readTrack(id).single().size)
        assertEquals(1000L, store.lastActivityMs(id))
    }

    @Test fun motionLog_thinsAndResumes() {
        val file = File(root, MotionLog.FILE)
        fun write(from: Int) = MotionLog(file).apply {
            for (i in 0 until 1000) add(1_000_000L + (from + i) * 10L, 1f, 2f, 9.81f, 0f, 0f, 0f)
            close()
        }
        write(0)
        file.appendText("1009999,1.0")
        write(1000)
        val lines = file.readLines()
        assertEquals(MotionLog.HEADER, lines.first())
        assertEquals(1, lines.count { it == MotionLog.HEADER })
        // 100 Hz primite, 50 Hz pastrate; randul taiat nu strica randul urmator.
        assertEquals(1000, lines.drop(1).count { it.split(',').size == 7 })
    }

    @Test fun gpxIsValidXml() {
        val xml = Gpx.build("Alergare & <parc>", listOf(listOf(p(1), p(2)), listOf(p(9))))
        val doc = javax.xml.parsers.DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(xml.byteInputStream())
        assertEquals(3, doc.getElementsByTagName("trkpt").length)
        assertEquals(2, doc.getElementsByTagName("trkseg").length)
    }
}
