package com.example.vitalaandmoveupsmarthealthandfitnessmonitoringsystem

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper

data class WorkoutRecord(
    val id: Long,
    val type: String,
    val durationSeconds: Long,
    val timestamp: String
)

data class UserRecord(
    val id: Long,
    val name: String,
    val email: String
)

class FitnessDatabaseHelper(context: Context) :
    SQLiteOpenHelper(context, DATABASE_NAME, null, DATABASE_VERSION) {

    companion object {
        private const val DATABASE_NAME = "fitness_tracker.db"
        private const val DATABASE_VERSION = 2

        // Table Users
        private const val TABLE_USERS = "users"
        private const val COLUMN_USER_ID = "user_id"
        private const val COLUMN_USER_NAME = "name"
        private const val COLUMN_USER_EMAIL = "email"
        private const val COLUMN_USER_PASSWORD = "password"

        // Table Daily Steps
        private const val TABLE_STEPS = "daily_steps"
        private const val COLUMN_STEP_USER_ID = "user_id"
        private const val COLUMN_STEP_DATE = "step_date"
        private const val COLUMN_STEP_COUNT = "step_count"

        // Table Workouts
        private const val TABLE_WORKOUTS = "workouts"
        private const val COLUMN_WORKOUT_USER_ID = "user_id"
        private const val COLUMN_WORKOUT_ID = "id"
        private const val COLUMN_WORKOUT_TYPE = "workout_type"
        private const val COLUMN_WORKOUT_DURATION = "duration_seconds"
        private const val COLUMN_WORKOUT_TIMESTAMP = "timestamp"
    }

    override fun onCreate(db: SQLiteDatabase) {
        val createUsersTable = """
            CREATE TABLE $TABLE_USERS (
                $COLUMN_USER_ID INTEGER PRIMARY KEY AUTOINCREMENT,
                $COLUMN_USER_NAME TEXT NOT NULL,
                $COLUMN_USER_EMAIL TEXT UNIQUE NOT NULL,
                $COLUMN_USER_PASSWORD TEXT NOT NULL
            )
        """.trimIndent()

        val createStepsTable = """
            CREATE TABLE $TABLE_STEPS (
                $COLUMN_STEP_USER_ID INTEGER NOT NULL DEFAULT 1,
                $COLUMN_STEP_DATE TEXT NOT NULL,
                $COLUMN_STEP_COUNT INTEGER NOT NULL DEFAULT 0,
                PRIMARY KEY ($COLUMN_STEP_USER_ID, $COLUMN_STEP_DATE)
            )
        """.trimIndent()

        val createWorkoutsTable = """
            CREATE TABLE $TABLE_WORKOUTS (
                $COLUMN_WORKOUT_ID INTEGER PRIMARY KEY AUTOINCREMENT,
                $COLUMN_WORKOUT_USER_ID INTEGER NOT NULL DEFAULT 1,
                $COLUMN_WORKOUT_TYPE TEXT NOT NULL,
                $COLUMN_WORKOUT_DURATION INTEGER NOT NULL,
                $COLUMN_WORKOUT_TIMESTAMP TEXT NOT NULL
            )
        """.trimIndent()

        db.execSQL(createUsersTable)
        db.execSQL(createStepsTable)
        db.execSQL(createWorkoutsTable)
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        if (oldVersion < 2) {
            db.execSQL("DROP TABLE IF EXISTS $TABLE_STEPS")
            db.execSQL("DROP TABLE IF EXISTS $TABLE_WORKOUTS")
            db.execSQL("DROP TABLE IF EXISTS $TABLE_USERS")
            onCreate(db)
        }
    }

    // User Authentication Methods

    fun registerUser(name: String, email: String, password: String): Long {
        val db = writableDatabase
        val values = ContentValues().apply {
            put(COLUMN_USER_NAME, name)
            put(COLUMN_USER_EMAIL, email.trim().lowercase())
            put(COLUMN_USER_PASSWORD, password)
        }
        return db.insert(TABLE_USERS, null, values)
    }

    fun loginUser(email: String, password: String): UserRecord? {
        val db = readableDatabase
        val cursor = db.query(
            TABLE_USERS,
            arrayOf(COLUMN_USER_ID, COLUMN_USER_NAME, COLUMN_USER_EMAIL),
            "$COLUMN_USER_EMAIL = ? AND $COLUMN_USER_PASSWORD = ?",
            arrayOf(email.trim().lowercase(), password),
            null,
            null,
            null
        )
        var user: UserRecord? = null
        if (cursor.moveToFirst()) {
            val id = cursor.getLong(cursor.getColumnIndexOrThrow(COLUMN_USER_ID))
            val name = cursor.getString(cursor.getColumnIndexOrThrow(COLUMN_USER_NAME))
            val userEmail = cursor.getString(cursor.getColumnIndexOrThrow(COLUMN_USER_EMAIL))
            user = UserRecord(id, name, userEmail)
        }
        cursor.close()
        return user
    }

    fun isEmailExists(email: String): Boolean {
        val db = readableDatabase
        val cursor = db.query(
            TABLE_USERS,
            arrayOf(COLUMN_USER_ID),
            "$COLUMN_USER_EMAIL = ?",
            arrayOf(email.trim().lowercase()),
            null,
            null,
            null
        )
        val exists = cursor.count > 0
        cursor.close()
        return exists
    }

    // Daily Steps Methods

    fun saveOrUpdateDailySteps(userId: Long, date: String, steps: Int) {
        val db = writableDatabase
        val values = ContentValues().apply {
            put(COLUMN_STEP_USER_ID, userId)
            put(COLUMN_STEP_DATE, date)
            put(COLUMN_STEP_COUNT, steps)
        }
        db.insertWithOnConflict(
            TABLE_STEPS,
            null,
            values,
            SQLiteDatabase.CONFLICT_REPLACE
        )
    }

    fun getDailySteps(userId: Long, date: String): Int {
        val db = readableDatabase
        val cursor = db.query(
            TABLE_STEPS,
            arrayOf(COLUMN_STEP_COUNT),
            "$COLUMN_STEP_USER_ID = ? AND $COLUMN_STEP_DATE = ?",
            arrayOf(userId.toString(), date),
            null,
            null,
            null
        )
        var steps = 0
        if (cursor.moveToFirst()) {
            steps = cursor.getInt(cursor.getColumnIndexOrThrow(COLUMN_STEP_COUNT))
        }
        cursor.close()
        return steps
    }

    // Workouts Methods

    fun insertWorkout(userId: Long, type: String, durationSeconds: Long, timestamp: String): Long {
        val db = writableDatabase
        val values = ContentValues().apply {
            put(COLUMN_WORKOUT_USER_ID, userId)
            put(COLUMN_WORKOUT_TYPE, type)
            put(COLUMN_WORKOUT_DURATION, durationSeconds)
            put(COLUMN_WORKOUT_TIMESTAMP, timestamp)
        }
        return db.insert(TABLE_WORKOUTS, null, values)
    }

    fun getAllWorkouts(userId: Long): List<WorkoutRecord> {
        val workoutList = mutableListOf<WorkoutRecord>()
        val db = readableDatabase
        val cursor = db.query(
            TABLE_WORKOUTS,
            arrayOf(COLUMN_WORKOUT_ID, COLUMN_WORKOUT_TYPE, COLUMN_WORKOUT_DURATION, COLUMN_WORKOUT_TIMESTAMP),
            "$COLUMN_WORKOUT_USER_ID = ?",
            arrayOf(userId.toString()),
            null,
            null,
            "$COLUMN_WORKOUT_ID DESC"
        )
        if (cursor.moveToFirst()) {
            do {
                val id = cursor.getLong(cursor.getColumnIndexOrThrow(COLUMN_WORKOUT_ID))
                val type = cursor.getString(cursor.getColumnIndexOrThrow(COLUMN_WORKOUT_TYPE))
                val duration = cursor.getLong(cursor.getColumnIndexOrThrow(COLUMN_WORKOUT_DURATION))
                val timestamp = cursor.getString(cursor.getColumnIndexOrThrow(COLUMN_WORKOUT_TIMESTAMP))
                workoutList.add(WorkoutRecord(id, type, duration, timestamp))
            } while (cursor.moveToNext())
        }
        cursor.close()
        return workoutList
    }

    fun getWorkoutCount(userId: Long): Int {
        val db = readableDatabase
        val cursor = db.rawQuery("SELECT COUNT(*) FROM $TABLE_WORKOUTS WHERE $COLUMN_WORKOUT_USER_ID = ?", arrayOf(userId.toString()))
        var count = 0
        if (cursor.moveToFirst()) {
            count = cursor.getInt(0)
        }
        cursor.close()
        return count
    }
}
