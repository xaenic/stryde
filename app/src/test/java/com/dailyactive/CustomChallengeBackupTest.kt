package com.dailyactive

import androidx.test.core.app.ApplicationProvider
import com.dailyactive.data.Backup
import com.dailyactive.domain.BackupData
import com.dailyactive.domain.ChallengeDraft
import com.dailyactive.domain.ChallengeMetric
import com.dailyactive.domain.ImportMode
import com.dailyactive.domain.decodeBackup
import com.dailyactive.domain.encodeBackup
import com.dailyactive.domain.toRow
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.YearMonth

/** Custom challenges travel in backups; files from before them leave the ones here alone. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class CustomChallengeBackupTest {
    private val graph get() = ApplicationProvider.getApplicationContext<DailyActiveApp>().graph
    private val dao get() = graph.db.challenges()

    @Before fun initWorkManager() {
        androidx.work.testing.WorkManagerTestInitHelper.initializeTestWorkManager(ApplicationProvider.getApplicationContext())
    }

    @After fun clear() = runBlocking { dao.clearCustom() }

    private fun row(title: String, km: Double) =
        ChallengeDraft(ChallengeMetric.DistanceKm, km, YearMonth.of(2027, 3)).toRow(title, now = 1)

    @Test fun replaceAndMergeRestoreThemOnce() = runBlocking {
        val backup = Backup(graph)
        dao.insertCustom(row("March hundred", 100.0))
        val file = decodeBackup(encodeBackup(backup.snapshot()))
        assertEquals(listOf("March hundred"), file.customChallenges!!.map { it.title })

        dao.clearCustom()
        dao.insertCustom(row("Made after the backup", 20.0))
        backup.restoreData(file, ImportMode.Replace)
        assertEquals(listOf("March hundred"), dao.allCustom().map { it.title })

        dao.insertCustom(row("Local", 30.0))
        backup.restoreData(file, ImportMode.Merge)
        backup.restoreData(file, ImportMode.Merge)
        assertEquals(listOf("Local", "March hundred"), dao.allCustom().map { it.title }.sorted())
    }

    @Test fun anOlderFileKeepsThemAndUnknownRowsAreSkipped() = runBlocking {
        val backup = Backup(graph)
        dao.insertCustom(row("Mine", 50.0))
        val snapshot = backup.snapshot()
        val old = BackupData(2, snapshot.sessions, snapshot.activityTypes, snapshot.settings)
        val decoded = decodeBackup(encodeBackup(old).replace(",\"customChallenges\":null", ""))
        assertNull(decoded.customChallenges)
        backup.restoreData(decoded, ImportMode.Replace)
        assertEquals(listOf("Mine"), dao.allCustom().map { it.title })

        val newer = snapshot.copy(customChallenges = listOf(row("From the future", 5.0).copy(metric = "Elevation"), row("Fine", 5.0)))
        backup.restoreData(decodeBackup(encodeBackup(newer)), ImportMode.Merge)
        assertEquals(listOf("Fine", "Mine"), dao.allCustom().map { it.title }.sorted())
    }
}
