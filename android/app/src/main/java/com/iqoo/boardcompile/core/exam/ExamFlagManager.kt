package com.iqoo.boardcompile.core.exam

import android.Manifest
import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import android.os.Build
import android.os.Handler
import android.os.Looper
import androidx.compose.runtime.Immutable
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.iqoo.boardcompile.MainActivity
import com.iqoo.boardcompile.core.compiler.DiagnosticSeverity
import com.iqoo.boardcompile.core.compiler.GraphDomain
import com.iqoo.boardcompile.core.compiler.GraphIR
import com.iqoo.boardcompile.core.compiler.GraphLinter
import com.iqoo.boardcompile.core.compiler.NodeType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import kotlin.math.abs

@Immutable
data class ExamDossier(
    val id: String,
    val title: String,
    val domain: GraphDomain,
    val vivaQuestions: List<String>,
    val examTraps: List<String>,
    val recallPoints: List<String>,
)

@Immutable
data class FlaggedExamRecord(
    val id: String,
    val title: String,
    val domain: GraphDomain,
    val professorNote: String,
    val examTimestamp: Long,
    val leadDays: Int,
    val vivaQuestions: List<String>,
    val examTraps: List<String>,
    val recallPoints: List<String>,
    val createdAt: Long,
)

/**
 * Native SQLite Exam Vault (`boardcompile_exams.db`) + deterministic exam dossier compiler +
 * real OS AlarmManager / heads-up notification scheduler.
 */
class ExamFlagManager(context: Context) {

    private val appContext = context.applicationContext
    private val dbHelper = ExamVaultDbHelper(appContext)
    private val mainHandler = Handler(Looper.getMainLooper())

    companion object {
        const val EXAM_RECALL_CHANNEL_ID = "exam_recall_channel"
        const val EXAM_RECALL_CHANNEL_NAME = "Exam Recall Alerts"
        const val ACTION_EXAM_RECALL = "com.iqoo.boardcompile.ACTION_EXAM_RECALL"

        const val EXTRA_EXAM_ID = "extra_exam_id"
        const val EXTRA_TITLE = "extra_exam_title"
        const val EXTRA_NOTE = "extra_professor_note"
        const val EXTRA_LEAD_DAYS = "extra_lead_days"
        const val EXTRA_VIVA_COUNT = "extra_viva_count"
        const val EXTRA_TOP_VIVA = "extra_top_viva"
        const val EXTRA_TOP_TRAP = "extra_top_trap"

        private const val DAY_MS = 86_400_000L

        fun createNotificationChannel(context: Context) {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
            val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
                ?: return
            val existing = manager.getNotificationChannel(EXAM_RECALL_CHANNEL_ID)
            if (existing != null && existing.importance >= NotificationManager.IMPORTANCE_HIGH) {
                return
            }
            val channel = NotificationChannel(
                EXAM_RECALL_CHANNEL_ID,
                EXAM_RECALL_CHANNEL_NAME,
                NotificationManager.IMPORTANCE_HIGH,
            ).apply {
                description = "Scheduled multi-day and preview heads-up alerts for flagged whiteboard dossiers"
                enableVibration(true)
                enableLights(true)
                lockscreenVisibility = Notification.VISIBILITY_PUBLIC
            }
            manager.createNotificationChannel(channel)
        }

        fun boardSignatureId(ir: GraphIR): String {
            val anchor = "${ir.title.trim()}|${ir.domain.name}|${ir.nodes.firstOrNull()?.label.orEmpty()}"
            return "exam_${abs(anchor.hashCode())}"
        }
    }

    /**
     * Builds an [ExamDossier] seamlessly from either online `/api/compile` `examPrep` payload
     * or 100% offline on-device node/linter synthesis (never uses static sample fixtures).
     */
    fun compileExamDossier(ir: GraphIR, professorNote: String): ExamDossier {
        val id = boardSignatureId(ir)
        val cleanNote = professorNote.trim()
        val aiPrep = ir.examPrep

        val mergedDiagnostics = GraphLinter.mergeDiagnostics(
            visionDiagnostics = ir.diagnostics,
            linterDiagnostics = GraphLinter.analyze(ir),
            ir = ir,
        ).distinctBy { "${it.code}:${it.message}" }

        val vivaQuestions = linkedSetOf<String>()
        aiPrep?.vivaQuestions
            ?.map { it.trim() }
            ?.filter { it.isNotBlank() }
            ?.forEach { vivaQuestions.add(it) }

        if (vivaQuestions.size < 3) {
            val decisions = ir.nodes.filter { it.type == NodeType.DECISION }
            val databases = ir.nodes.filter { it.type == NodeType.DATABASE }
            val processes = ir.nodes.filter { it.type == NodeType.PROCESS || it.type == NodeType.CONCEPT }

            decisions.firstOrNull()?.let { dec ->
                val outLabels = ir.edges
                    .filter { it.from == dec.id }
                    .mapNotNull { it.label.takeIf(String::isNotBlank) }
                    .distinct()
                val branchText = if (outLabels.isNotEmpty()) {
                    outLabels.joinToString(" / ")
                } else {
                    "True vs False paths"
                }
                vivaQuestions.add(
                    "At decision '${dec.label}', what exact condition determines $branchText and what happens on fallback?",
                )
            }

            if (ir.sqlDdl.isNotBlank() || databases.isNotEmpty()) {
                val tables = databases.joinToString(", ") { it.label }.ifBlank { "the schema tables" }
                vivaQuestions.add(
                    "Explain the primary keys, foreign-key relationships, and integrity constraints across $tables.",
                )
            }

            if (ir.equations.isNotEmpty()) {
                vivaQuestions.add(
                    "Walk through the key relation '${ir.equations.first()}' and how changing its dominant input alters output.",
                )
            }

            if (processes.size >= 2) {
                val mid = processes[processes.size / 2]
                vivaQuestions.add(
                    "Trace '${ir.nodes.first().label}' to '${ir.nodes.last().label}': what downstream failure or bottleneck occurs if '${mid.label}' stalls?",
                )
            } else if (ir.nodes.isNotEmpty()) {
                vivaQuestions.add(
                    "What are the preconditions and outputs of '${ir.nodes.first().label}' in '${ir.title}'?",
                )
            }

            if (cleanNote.isNotBlank() && vivaQuestions.size < 3) {
                vivaQuestions.add(
                    "Addressing note '${cleanNote.take(80)}': how would you justify this ${ir.domain.displayLabel} diagram in an oral viva?",
                )
            }
        }

        val examTraps = linkedSetOf<String>()
        aiPrep?.commonTraps
            ?.map { it.trim() }
            ?.filter { it.isNotBlank() }
            ?.forEach { examTraps.add(it) }

        mergedDiagnostics
            .sortedBy {
                when (it.severity) {
                    DiagnosticSeverity.ERROR -> 0
                    DiagnosticSeverity.WARNING -> 1
                    DiagnosticSeverity.INFO -> 2
                }
            }
            .forEach { diag ->
                val nodeHint = if (diag.nodeIds.isNotEmpty()) {
                    " (${diag.nodeIds.joinToString(", ") { "#$it" }})"
                } else {
                    ""
                }
                examTraps.add("[${diag.code}] ${diag.message}$nodeHint")
            }

        if (examTraps.isEmpty()) {
            when (ir.domain) {
                GraphDomain.BIOLOGY -> examTraps.add("Verify intermediate enzymes, cofactors, and reversible vs irreversible exits along ${ir.title}.")
                GraphDomain.DATABASE -> examTraps.add("Check column data types, primary/foreign key constraints, and nullability in ${ir.title}.")
                GraphDomain.SOFTWARE -> examTraps.add("Verify every decision branch handles both normal return and failure/timeout paths.")
                GraphDomain.MATH -> examTraps.add("Double-check domain restrictions, boundary conditions, and units on every transformation.")
                GraphDomain.PHYSICS, GraphDomain.ENGINEERING -> examTraps.add("Verify SI unit prefixes (kΩ, nF, µF, Hz), 2π factors, and boundary approximations in ${ir.title}.")
                GraphDomain.BUSINESS, GraphDomain.PROCESS -> examTraps.add("Account for drop-off/escalation recovery paths, handoffs, and stage bottlenecks.")
                GraphDomain.GENERAL -> examTraps.add("Verify directional arrows and transition conditions between every captured block.")
            }
        }

        val recallPoints = linkedSetOf<String>()
        aiPrep?.quickRevisionBullets
            ?.map { it.trim() }
            ?.filter { it.isNotBlank() }
            ?.forEach { recallPoints.add(it) }

        ir.takeaways
            .map { it.trim() }
            .filter { it.isNotBlank() }
            .forEach { recallPoints.add(it) }

        ir.equations
            .map { it.trim() }
            .filter { it.isNotBlank() }
            .forEach { recallPoints.add("Formula: $it") }

        if (recallPoints.isEmpty() && ir.nodes.isNotEmpty()) {
            val sequence = ir.nodes.take(6).joinToString(" -> ") { it.label }
            recallPoints.add("Flow (${ir.nodes.size} nodes, ${ir.edges.size} edges): $sequence")
            if (ir.summary.isNotBlank()) {
                recallPoints.add(ir.summary)
            }
        }

        return ExamDossier(
            id = id,
            title = ir.title.ifBlank { "Compiled Whiteboard" },
            domain = ir.domain,
            vivaQuestions = vivaQuestions.take(4),
            examTraps = examTraps.take(4),
            recallPoints = recallPoints.take(4),
        )
    }

    suspend fun saveAndScheduleExam(
        ir: GraphIR,
        professorNote: String,
        examTimestamp: Long,
        leadDays: Int,
    ): FlaggedExamRecord = withContext(Dispatchers.IO) {
        val dossier = compileExamDossier(ir, professorNote)
        val cleanLeadDays = leadDays.coerceIn(1, 14)
        val record = FlaggedExamRecord(
            id = dossier.id,
            title = dossier.title,
            domain = dossier.domain,
            professorNote = professorNote.trim(),
            examTimestamp = examTimestamp,
            leadDays = cleanLeadDays,
            vivaQuestions = dossier.vivaQuestions,
            examTraps = dossier.examTraps,
            recallPoints = dossier.recallPoints,
            createdAt = System.currentTimeMillis(),
        )
        dbHelper.upsertRecord(record)
        scheduleRecallAlarm(record)
        record
    }

    suspend fun listFlaggedExams(): List<FlaggedExamRecord> = withContext(Dispatchers.IO) {
        dbHelper.getAllRecords()
    }

    suspend fun deleteFlaggedExam(examId: String) = withContext(Dispatchers.IO) {
        dbHelper.deleteRecord(examId)
        cancelRecallAlarm(examId)
    }

    fun schedulePreviewRecallAlert5s(
        ir: GraphIR,
        professorNote: String,
        leadDays: Int,
    ): ExamDossier {
        createNotificationChannel(appContext)
        val dossier = compileExamDossier(ir, professorNote)
        val cleanNote = professorNote.trim().ifBlank { "Sir marked important for exam" }
        val cleanLead = leadDays.coerceIn(1, 14)
        val requestCode = 900_000 + abs(dossier.id.hashCode() % 90_000)

        val intent = buildRecallIntent(
            examId = dossier.id,
            title = dossier.title,
            note = cleanNote,
            leadDays = cleanLead,
            vivaQuestions = dossier.vivaQuestions,
            examTraps = dossier.examTraps,
        )
        val pendingIntent = PendingIntent.getBroadcast(
            appContext,
            requestCode,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val triggerAt = System.currentTimeMillis() + 5_000L
        val alarmManager = appContext.getSystemService(Context.ALARM_SERVICE) as? AlarmManager
        if (alarmManager != null) {
            scheduleCompatAlarm(alarmManager, triggerAt, pendingIntent)
        }

        // Also dispatch on main handler at exactly 5.0s after cancelling the backup alarm so
        // Android Doze batching never delays live preview notifications on stage.
        mainHandler.postDelayed({
            alarmManager?.cancel(pendingIntent)
            appContext.sendBroadcast(intent)
        }, 5_000L)

        return dossier
    }

    private fun scheduleRecallAlarm(record: FlaggedExamRecord) {
        createNotificationChannel(appContext)
        val alarmManager = appContext.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
        val now = System.currentTimeMillis()
        val rawTrigger = record.examTimestamp - (record.leadDays * DAY_MS)
        val triggerAt = if (rawTrigger > now + 5_000L) rawTrigger else now + 15_000L

        val intent = buildRecallIntent(
            examId = record.id,
            title = record.title,
            note = record.professorNote.ifBlank { "Marked for exam recall" },
            leadDays = record.leadDays,
            vivaQuestions = record.vivaQuestions,
            examTraps = record.examTraps,
        )
        val requestCode = abs(record.id.hashCode() % 800_000) + 1000
        val pendingIntent = PendingIntent.getBroadcast(
            appContext,
            requestCode,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        scheduleCompatAlarm(alarmManager, triggerAt, pendingIntent)
    }

    private fun cancelRecallAlarm(examId: String) {
        val alarmManager = appContext.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
        val requestCode = abs(examId.hashCode() % 800_000) + 1000
        val intent = Intent(appContext, ExamRecallReceiver::class.java).apply {
            action = ACTION_EXAM_RECALL
        }
        val pendingIntent = PendingIntent.getBroadcast(
            appContext,
            requestCode,
            intent,
            PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE,
        )
        if (pendingIntent != null) {
            alarmManager.cancel(pendingIntent)
            pendingIntent.cancel()
        }
    }

    private fun scheduleCompatAlarm(
        alarmManager: AlarmManager,
        triggerAtMillis: Long,
        pendingIntent: PendingIntent,
    ) {
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && alarmManager.canScheduleExactAlarms()) {
                alarmManager.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAtMillis, pendingIntent)
            } else {
                alarmManager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAtMillis, pendingIntent)
            }
        } catch (_: SecurityException) {
            alarmManager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAtMillis, pendingIntent)
        }
    }

    private fun buildRecallIntent(
        examId: String,
        title: String,
        note: String,
        leadDays: Int,
        vivaQuestions: List<String>,
        examTraps: List<String>,
    ): Intent {
        return Intent(appContext, ExamRecallReceiver::class.java).apply {
            action = ACTION_EXAM_RECALL
            putExtra(EXTRA_EXAM_ID, examId)
            putExtra(EXTRA_TITLE, title)
            putExtra(EXTRA_NOTE, note)
            putExtra(EXTRA_LEAD_DAYS, leadDays)
            putExtra(EXTRA_VIVA_COUNT, vivaQuestions.size)
            putExtra(EXTRA_TOP_VIVA, vivaQuestions.firstOrNull().orEmpty())
            putExtra(EXTRA_TOP_TRAP, examTraps.firstOrNull().orEmpty())
        }
    }
}

class ExamRecallReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        ExamFlagManager.createNotificationChannel(context)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS,
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) return
        }

        val examId = intent.getStringExtra(ExamFlagManager.EXTRA_EXAM_ID).orEmpty()
        val title = intent.getStringExtra(ExamFlagManager.EXTRA_TITLE).orEmpty().ifBlank { "Flagged Whiteboard" }
        val note = intent.getStringExtra(ExamFlagManager.EXTRA_NOTE).orEmpty().ifBlank { "Sir marked important" }
        val leadDays = intent.getIntExtra(ExamFlagManager.EXTRA_LEAD_DAYS, 3)
        val vivaCount = intent.getIntExtra(ExamFlagManager.EXTRA_VIVA_COUNT, 3)
        val topViva = intent.getStringExtra(ExamFlagManager.EXTRA_TOP_VIVA).orEmpty()
        val topTrap = intent.getStringExtra(ExamFlagManager.EXTRA_TOP_TRAP).orEmpty()

        val notifTitle = "Exam in $leadDays Days · $title"
        val notifBody = "$note — tap to review $vivaCount viva questions & traps"
        val expandedText = buildString {
            append(notifBody)
            if (topViva.isNotBlank()) {
                append("\nViva Q1: $topViva")
            }
            if (topTrap.isNotBlank()) {
                append("\nTrap Alert: $topTrap")
            }
        }

        val openIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(ExamFlagManager.EXTRA_EXAM_ID, examId)
        }
        val contentIntent = PendingIntent.getActivity(
            context,
            abs(examId.hashCode() % 100_000) + 77,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val smallIcon = context.applicationInfo.icon.takeIf { it != 0 }
            ?: android.R.drawable.ic_dialog_info

        val notification = NotificationCompat.Builder(context, ExamFlagManager.EXAM_RECALL_CHANNEL_ID)
            .setSmallIcon(smallIcon)
            .setContentTitle(notifTitle)
            .setContentText(notifBody)
            .setStyle(NotificationCompat.BigTextStyle().bigText(expandedText))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setDefaults(NotificationCompat.DEFAULT_ALL)
            .setAutoCancel(true)
            .setContentIntent(contentIntent)
            .build()

        try {
            NotificationManagerCompat.from(context).notify(
                abs(examId.hashCode()) + 2026,
                notification,
            )
        } catch (_: SecurityException) {
            // Permission revoked concurrently; fail safely without crashing receiver.
        }
    }
}

private class ExamVaultDbHelper(context: Context) : SQLiteOpenHelper(
    context,
    DB_NAME,
    null,
    DB_VERSION,
) {
    companion object {
        private const val DB_NAME = "boardcompile_exams.db"
        private const val DB_VERSION = 1
        private const val TABLE_FLAGGED_EXAMS = "flagged_exams"
    }

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS $TABLE_FLAGGED_EXAMS (
                id TEXT PRIMARY KEY,
                title TEXT NOT NULL,
                domain TEXT NOT NULL,
                professorNote TEXT NOT NULL,
                examTimestamp INTEGER NOT NULL,
                leadDays INTEGER NOT NULL,
                vivaQuestionsJson TEXT NOT NULL,
                examTrapsJson TEXT NOT NULL,
                recallPointsJson TEXT NOT NULL,
                createdAt INTEGER NOT NULL
            )
            """.trimIndent(),
        )
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        db.execSQL("DROP TABLE IF EXISTS $TABLE_FLAGGED_EXAMS")
        onCreate(db)
    }

    fun upsertRecord(record: FlaggedExamRecord) {
        val db = writableDatabase
        val values = ContentValues().apply {
            put("id", record.id)
            put("title", record.title)
            put("domain", record.domain.name)
            put("professorNote", record.professorNote)
            put("examTimestamp", record.examTimestamp)
            put("leadDays", record.leadDays)
            put("vivaQuestionsJson", listToJsonArrayString(record.vivaQuestions))
            put("examTrapsJson", listToJsonArrayString(record.examTraps))
            put("recallPointsJson", listToJsonArrayString(record.recallPoints))
            put("createdAt", record.createdAt)
        }
        db.insertWithOnConflict(TABLE_FLAGGED_EXAMS, null, values, SQLiteDatabase.CONFLICT_REPLACE)
    }

    fun getAllRecords(): List<FlaggedExamRecord> {
        val db = readableDatabase
        val list = mutableListOf<FlaggedExamRecord>()
        db.rawQuery(
            """
            SELECT id, title, domain, professorNote, examTimestamp, leadDays,
                   vivaQuestionsJson, examTrapsJson, recallPointsJson, createdAt
            FROM $TABLE_FLAGGED_EXAMS
            ORDER BY examTimestamp ASC, createdAt DESC
            """.trimIndent(),
            null,
        ).use { cursor ->
            while (cursor.moveToNext()) {
                val id = cursor.getString(0)
                val title = cursor.getString(1)
                val domainRaw = cursor.getString(2)
                val note = cursor.getString(3)
                val examTimestamp = cursor.getLong(4)
                val leadDays = cursor.getInt(5)
                val vivaJson = cursor.getString(6)
                val trapsJson = cursor.getString(7)
                val recallJson = cursor.getString(8)
                val createdAt = cursor.getLong(9)

                val domain = GraphDomain.entries.firstOrNull {
                    it.name.equals(domainRaw, ignoreCase = true)
                } ?: GraphDomain.GENERAL

                list.add(
                    FlaggedExamRecord(
                        id = id,
                        title = title,
                        domain = domain,
                        professorNote = note,
                        examTimestamp = examTimestamp,
                        leadDays = leadDays,
                        vivaQuestions = jsonArrayStringToList(vivaJson),
                        examTraps = jsonArrayStringToList(trapsJson),
                        recallPoints = jsonArrayStringToList(recallJson),
                        createdAt = createdAt,
                    ),
                )
            }
        }
        return list
    }

    fun deleteRecord(examId: String) {
        val db = writableDatabase
        db.delete(TABLE_FLAGGED_EXAMS, "id = ?", arrayOf(examId))
    }

    private fun listToJsonArrayString(items: List<String>): String {
        val arr = JSONArray()
        items.forEach { arr.put(it) }
        return arr.toString()
    }

    private fun jsonArrayStringToList(raw: String): List<String> {
        return try {
            val arr = JSONArray(raw)
            buildList {
                for (i in 0 until arr.length()) {
                    val value = arr.optString(i).trim()
                    if (value.isNotEmpty()) add(value)
                }
            }
        } catch (_: Exception) {
            emptyList()
        }
    }
}
