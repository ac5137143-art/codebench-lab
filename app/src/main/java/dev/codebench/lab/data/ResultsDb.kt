package dev.codebench.lab.data

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper

/** One stored benchmark run (statistics only, raw samples are kept compactly as CSV). */
data class RunRecord(
    val id: Long,
    val createdAt: Long,
    val kernelId: Int,
    val kernelName: String,
    val engine: String,
    val n: Long,
    val warmup: Int,
    val iters: Int,
    val digest: Long?,
    val medianNs: Double,
    val meanNs: Double,
    val minNs: Double,
    val maxNs: Double,
    val p95Ns: Double,
    val stddevNs: Double,
    val outliersRemoved: Int,
    val samplesCsv: String,
    val deviceModel: String,
    val abi: String,
    val cores: Int,
    val error: String?,
)

/** SQLite storage for benchmark results: append-only history, indexed by kernel/engine/time. */
class ResultsDb(context: Context) : SQLiteOpenHelper(context.applicationContext, DB_NAME, null, DB_VERSION) {

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE runs (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                created_at INTEGER NOT NULL,
                kernel_id INTEGER NOT NULL,
                kernel_name TEXT NOT NULL,
                engine TEXT NOT NULL,
                n INTEGER NOT NULL,
                warmup INTEGER NOT NULL,
                iters INTEGER NOT NULL,
                digest TEXT,
                median_ns REAL NOT NULL,
                mean_ns REAL NOT NULL,
                min_ns REAL NOT NULL,
                max_ns REAL NOT NULL,
                p95_ns REAL NOT NULL,
                stddev_ns REAL NOT NULL,
                outliers INTEGER NOT NULL DEFAULT 0,
                samples_csv TEXT NOT NULL DEFAULT '',
                device_model TEXT NOT NULL DEFAULT '',
                abi TEXT NOT NULL DEFAULT '',
                cores INTEGER NOT NULL DEFAULT 0,
                error TEXT
            )
            """.trimIndent()
        )
        db.execSQL("CREATE INDEX idx_runs_kernel ON runs(kernel_id, engine, created_at)")
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        db.execSQL("DROP TABLE IF EXISTS runs")
        onCreate(db)
    }

    fun insert(record: RunRecord): Long {
        val cv = ContentValues().apply {
            put("created_at", record.createdAt)
            put("kernel_id", record.kernelId)
            put("kernel_name", record.kernelName)
            put("engine", record.engine)
            put("n", record.n)
            put("warmup", record.warmup)
            put("iters", record.iters)
            put("digest", record.digest?.let { java.lang.Long.toUnsignedString(it) })
            put("median_ns", record.medianNs)
            put("mean_ns", record.meanNs)
            put("min_ns", record.minNs)
            put("max_ns", record.maxNs)
            put("p95_ns", record.p95Ns)
            put("stddev_ns", record.stddevNs)
            put("outliers", record.outliersRemoved)
            put("samples_csv", record.samplesCsv)
            put("device_model", record.deviceModel)
            put("abi", record.abi)
            put("cores", record.cores)
            put("error", record.error)
        }
        return writableDatabase.insert("runs", null, cv)
    }

    fun list(limit: Int = 200): List<RunRecord> {
        val out = ArrayList<RunRecord>()
        readableDatabase.rawQuery(
            "SELECT id, created_at, kernel_id, kernel_name, engine, n, warmup, iters, digest, " +
                "median_ns, mean_ns, min_ns, max_ns, p95_ns, stddev_ns, outliers, samples_csv, " +
                "device_model, abi, cores, error FROM runs ORDER BY id DESC LIMIT ?",
            arrayOf(limit.toString()),
        ).use { c ->
            while (c.moveToNext()) {
                out.add(
                    RunRecord(
                        id = c.getLong(0),
                        createdAt = c.getLong(1),
                        kernelId = c.getInt(2),
                        kernelName = c.getString(3),
                        engine = c.getString(4),
                        n = c.getLong(5),
                        warmup = c.getInt(6),
                        iters = c.getInt(7),
                        digest = c.getString(8)?.toULongOrNull()?.toLong(),
                        medianNs = c.getDouble(9),
                        meanNs = c.getDouble(10),
                        minNs = c.getDouble(11),
                        maxNs = c.getDouble(12),
                        p95Ns = c.getDouble(13),
                        stddevNs = c.getDouble(14),
                        outliersRemoved = c.getInt(15),
                        samplesCsv = c.getString(16),
                        deviceModel = c.getString(17),
                        abi = c.getString(18),
                        cores = c.getInt(19),
                        error = c.getString(20),
                    )
                )
            }
        }
        return out
    }

    fun clear() {
        writableDatabase.delete("runs", null, null)
    }

    fun count(): Int {
        readableDatabase.rawQuery("SELECT COUNT(*) FROM runs", null).use { c ->
            return if (c.moveToFirst()) c.getInt(0) else 0
        }
    }

    companion object {
        const val DB_NAME = "codebench.db"
        const val DB_VERSION = 1
    }
}
