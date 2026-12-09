package com.example.vitalaandmoveupsmarthealthandfitnessmonitoringsystem

import android.Manifest
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.widget.Button
import android.widget.EditText
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class MainActivity : AppCompatActivity(), SensorEventListener {

    private lateinit var dbHelper: FitnessDatabaseHelper
    private lateinit var sharedPreferences: SharedPreferences

    // User Session
    private var activeUserId: Long = -1L
    private var activeUserName: String = ""
    private var activeUserEmail: String = ""

    // UI Elements
    private lateinit var tvUserWelcome: TextView
    private lateinit var tvUserEmail: TextView
    private lateinit var btnLogout: Button
    private lateinit var tvSteps: TextView
    private lateinit var tvCalories: TextView
    private lateinit var tvWater: TextView
    private lateinit var btnWater: Button
    private lateinit var etWorkoutType: EditText
    private lateinit var tvWorkoutTimer: TextView
    private lateinit var btnWorkout: Button
    private lateinit var tvWorkout: TextView
    private lateinit var tvHistory: TextView

    // Water Intake
    private var waterIntake = 0

    // Sensor & Service Management
    private var sensorManager: SensorManager? = null
    private var stepCounterSensor: Sensor? = null
    private var stepDetectorSensor: Sensor? = null

    private var todayDateStr = ""
    private var stepsAtStartOfDay = 0
    private var sensorBaselineSteps = -1
    private var currentTodaySteps = 0

    // Workout Tracking
    private var isWorkingOut = false
    private var workoutStartTime = 0L
    private var currentWorkoutType = "Workout"
    private val handler = Handler(Looper.getMainLooper())

    private val stepUpdateReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action == StepTrackerService.ACTION_STEP_UPDATED) {
                val updatedSteps = intent.getIntExtra(StepTrackerService.EXTRA_STEPS, currentTodaySteps)
                currentTodaySteps = updatedSteps
                updateStepUI(currentTodaySteps)
            }
        }
    }

    private val timerRunnable = object : Runnable {
        override fun run() {
            if (isWorkingOut && workoutStartTime > 0) {
                val elapsedSeconds = (System.currentTimeMillis() - workoutStartTime) / 1000
                tvWorkoutTimer.text = formatDuration(elapsedSeconds)
                handler.postDelayed(this, 1000)
            }
        }
    }

    private val requestPermissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { permissions ->
            val activityGranted = permissions[Manifest.permission.ACTIVITY_RECOGNITION] ?: true
            if (!activityGranted) {
                Toast.makeText(
                    this,
                    "Physical Activity permission denied. Step tracking may not work accurately.",
                    Toast.LENGTH_LONG
                ).show()
            }
            registerStepSensor()
            startBackgroundStepService()
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        sharedPreferences = getSharedPreferences("vital_fitness_prefs", Context.MODE_PRIVATE)
        activeUserId = sharedPreferences.getLong("active_user_id", -1L)

        if (activeUserId == -1L) {
            redirectToLogin()
            return
        }

        setContentView(R.layout.activity_main)

        dbHelper = FitnessDatabaseHelper(this)
        activeUserName = sharedPreferences.getString("active_user_name", "User") ?: "User"
        activeUserEmail = sharedPreferences.getString("active_user_email", "") ?: ""

        initViews()
        setupListeners()
        loadSavedState()

        checkAndRequestPermissions()
    }

    private fun redirectToLogin() {
        val intent = Intent(this, LoginActivity::class.java)
        intent.flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK
        startActivity(intent)
        finish()
    }

    private fun initViews() {
        tvUserWelcome = findViewById(R.id.tvUserWelcome)
        tvUserEmail = findViewById(R.id.tvUserEmail)
        btnLogout = findViewById(R.id.btnLogout)
        tvSteps = findViewById(R.id.tvSteps)
        tvCalories = findViewById(R.id.tvCalories)
        tvWater = findViewById(R.id.tvWater)
        btnWater = findViewById(R.id.btnWater)
        etWorkoutType = findViewById(R.id.etWorkoutType)
        tvWorkoutTimer = findViewById(R.id.tvWorkoutTimer)
        btnWorkout = findViewById(R.id.btnWorkout)
        tvWorkout = findViewById(R.id.tvWorkout)
        tvHistory = findViewById(R.id.tvHistory)

        tvUserWelcome.text = "Hello, $activeUserName!"
        tvUserEmail.text = activeUserEmail
    }

    private fun setupListeners() {
        btnLogout.setOnClickListener {
            logoutUser()
        }

        btnWater.setOnClickListener {
            waterIntake += 250
            tvWater.text = "$waterIntake / 2000 ml"
            val userWaterKey = "water_intake_$activeUserId"
            sharedPreferences.edit().putInt(userWaterKey, waterIntake).apply()
            Toast.makeText(this, "Water added successfully!", Toast.LENGTH_SHORT).show()
        }

        btnWorkout.setOnClickListener {
            if (isWorkingOut) {
                stopWorkout()
            } else {
                startWorkout()
            }
        }
    }

    private fun logoutUser() {
        // Stop background service
        val serviceIntent = Intent(this, StepTrackerService::class.java)
        stopService(serviceIntent)

        // Clear active session
        sharedPreferences.edit()
            .remove("active_user_id")
            .remove("active_user_name")
            .remove("active_user_email")
            .apply()

        Toast.makeText(this, "Logged out successfully", Toast.LENGTH_SHORT).show()
        redirectToLogin()
    }

    private fun loadSavedState() {
        todayDateStr = getTodayDateString()
        currentTodaySteps = dbHelper.getDailySteps(activeUserId, todayDateStr)
        updateStepUI(currentTodaySteps)

        val userWaterKey = "water_intake_$activeUserId"
        waterIntake = sharedPreferences.getInt(userWaterKey, 0)
        tvWater.text = "$waterIntake / 2000 ml"

        loadWorkoutHistory()
        restoreOngoingWorkout()
    }

    private fun checkAndRequestPermissions() {
        sensorManager = getSystemService(Context.SENSOR_SERVICE) as SensorManager

        val permissionsToRequest = mutableListOf<String>()

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.ACTIVITY_RECOGNITION) != PackageManager.PERMISSION_GRANTED) {
                permissionsToRequest.add(Manifest.permission.ACTIVITY_RECOGNITION)
            }
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
                permissionsToRequest.add(Manifest.permission.POST_NOTIFICATIONS)
            }
        }

        if (permissionsToRequest.isNotEmpty()) {
            requestPermissionLauncher.launch(permissionsToRequest.toTypedArray())
        } else {
            registerStepSensor()
            startBackgroundStepService()
        }
    }

    private fun startBackgroundStepService() {
        val intent = Intent(this, StepTrackerService::class.java)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            startForegroundService(intent)
        } else {
            startService(intent)
        }
    }

    private fun registerStepSensor() {
        val sm = sensorManager ?: return

        stepCounterSensor = sm.getDefaultSensor(Sensor.TYPE_STEP_COUNTER)
        if (stepCounterSensor != null) {
            sm.registerListener(this, stepCounterSensor, SensorManager.SENSOR_DELAY_UI)
        } else {
            stepDetectorSensor = sm.getDefaultSensor(Sensor.TYPE_STEP_DETECTOR)
            if (stepDetectorSensor != null) {
                sm.registerListener(this, stepDetectorSensor, SensorManager.SENSOR_DELAY_UI)
            } else {
                Toast.makeText(
                    this,
                    "No step sensor available on this device.",
                    Toast.LENGTH_SHORT
                ).show()
            }
        }
    }

    override fun onSensorChanged(event: SensorEvent?) {
        if (event == null || activeUserId == -1L) return

        val currentDate = getTodayDateString()
        if (currentDate != todayDateStr) {
            todayDateStr = currentDate
            currentTodaySteps = dbHelper.getDailySteps(activeUserId, todayDateStr)
            sensorBaselineSteps = -1
        }

        val userPrefix = "u_${activeUserId}_"

        if (event.sensor.type == Sensor.TYPE_STEP_COUNTER) {
            val rawSteps = event.values[0].toInt()

            val savedBaselineDate = sharedPreferences.getString("${userPrefix}baseline_date", "")
            val savedBaselineSteps = sharedPreferences.getInt("${userPrefix}baseline_steps", -1)

            if (savedBaselineDate != todayDateStr || savedBaselineSteps == -1 || rawSteps < savedBaselineSteps) {
                sensorBaselineSteps = rawSteps
                stepsAtStartOfDay = dbHelper.getDailySteps(activeUserId, todayDateStr)
                sharedPreferences.edit()
                    .putString("${userPrefix}baseline_date", todayDateStr)
                    .putInt("${userPrefix}baseline_steps", rawSteps)
                    .putInt("${userPrefix}steps_start_day", stepsAtStartOfDay)
                    .apply()
            } else {
                sensorBaselineSteps = savedBaselineSteps
                stepsAtStartOfDay = sharedPreferences.getInt("${userPrefix}steps_start_day", dbHelper.getDailySteps(activeUserId, todayDateStr))
            }

            val stepsSinceBaseline = (rawSteps - sensorBaselineSteps).coerceAtLeast(0)
            currentTodaySteps = stepsAtStartOfDay + stepsSinceBaseline
            dbHelper.saveOrUpdateDailySteps(activeUserId, todayDateStr, currentTodaySteps)
            updateStepUI(currentTodaySteps)

        } else if (event.sensor.type == Sensor.TYPE_STEP_DETECTOR) {
            if (event.values[0] == 1.0f) {
                currentTodaySteps += 1
                dbHelper.saveOrUpdateDailySteps(activeUserId, todayDateStr, currentTodaySteps)
                updateStepUI(currentTodaySteps)
            }
        }
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {
        // No action required
    }

    private fun updateStepUI(steps: Int) {
        tvSteps.text = "$steps"
        val caloriesBurned = steps * 0.04
        tvCalories.text = String.format(Locale.getDefault(), "Calories burned: %.1f kcal", caloriesBurned)
    }

    private fun startWorkout() {
        val inputType = etWorkoutType.text.toString().trim()
        currentWorkoutType = if (inputType.isNotEmpty()) inputType else "Workout"

        isWorkingOut = true
        workoutStartTime = System.currentTimeMillis()

        val userPrefix = "u_${activeUserId}_"
        sharedPreferences.edit()
            .putBoolean("${userPrefix}is_working_out", true)
            .putLong("${userPrefix}workout_start_time", workoutStartTime)
            .putString("${userPrefix}workout_type", currentWorkoutType)
            .apply()

        btnWorkout.text = "Stop Workout"
        etWorkoutType.isEnabled = false

        handler.removeCallbacks(timerRunnable)
        handler.post(timerRunnable)

        Toast.makeText(this, "Workout started!", Toast.LENGTH_SHORT).show()
    }

    private fun stopWorkout() {
        val elapsedMillis = System.currentTimeMillis() - workoutStartTime
        val durationSeconds = (elapsedMillis / 1000).coerceAtLeast(0)

        val timestamp = SimpleDateFormat("MMM dd, yyyy HH:mm", Locale.getDefault()).format(Date())

        dbHelper.insertWorkout(activeUserId, currentWorkoutType, durationSeconds, timestamp)

        val userPrefix = "u_${activeUserId}_"
        sharedPreferences.edit()
            .remove("${userPrefix}is_working_out")
            .remove("${userPrefix}workout_start_time")
            .remove("${userPrefix}workout_type")
            .apply()

        isWorkingOut = false
        workoutStartTime = 0L
        handler.removeCallbacks(timerRunnable)

        btnWorkout.text = "Start Workout"
        etWorkoutType.isEnabled = true
        tvWorkoutTimer.text = "00:00:00"

        Toast.makeText(this, "Workout saved successfully!", Toast.LENGTH_SHORT).show()

        loadWorkoutHistory()
    }

    private fun restoreOngoingWorkout() {
        val userPrefix = "u_${activeUserId}_"
        val ongoing = sharedPreferences.getBoolean("${userPrefix}is_working_out", false)
        if (ongoing) {
            val startTime = sharedPreferences.getLong("${userPrefix}workout_start_time", 0L)
            val savedType = sharedPreferences.getString("${userPrefix}workout_type", "Workout") ?: "Workout"

            if (startTime > 0) {
                isWorkingOut = true
                workoutStartTime = startTime
                currentWorkoutType = savedType

                etWorkoutType.setText(savedType)
                etWorkoutType.isEnabled = false
                btnWorkout.text = "Stop Workout"

                val elapsedSeconds = (System.currentTimeMillis() - workoutStartTime) / 1000
                tvWorkoutTimer.text = formatDuration(elapsedSeconds)

                handler.removeCallbacks(timerRunnable)
                handler.post(timerRunnable)
            } else {
                clearOngoingWorkoutPref()
            }
        }
    }

    private fun clearOngoingWorkoutPref() {
        isWorkingOut = false
        workoutStartTime = 0L
        val userPrefix = "u_${activeUserId}_"
        sharedPreferences.edit()
            .remove("${userPrefix}is_working_out")
            .remove("${userPrefix}workout_start_time")
            .remove("${userPrefix}workout_type")
            .apply()
    }

    private fun loadWorkoutHistory() {
        val workouts = dbHelper.getAllWorkouts(activeUserId)
        if (workouts.isEmpty()) {
            tvWorkout.text = "No workout recorded yet"
            tvHistory.text = "No workout history"
        } else {
            val lastWorkout = workouts.first()
            val totalCount = workouts.size
            tvWorkout.text = "Workouts Completed: $totalCount (Latest: ${lastWorkout.type} - ${formatDuration(lastWorkout.durationSeconds)})"

            val historyText = workouts.joinToString("\n") { record ->
                "• ${record.type} - ${formatDuration(record.durationSeconds)} (${record.timestamp})"
            }
            tvHistory.text = historyText
        }
    }

    private fun getTodayDateString(): String {
        return SimpleDateFormat("yyyy-MM-dd", Locale.getDefault()).format(Date())
    }

    private fun formatDuration(seconds: Long): String {
        val hrs = seconds / 3600
        val mins = (seconds % 3600) / 60
        val secs = seconds % 60
        return String.format(Locale.getDefault(), "%02d:%02d:%02d", hrs, mins, secs)
    }

    override fun onResume() {
        super.onResume()
        ContextCompat.registerReceiver(
            this,
            stepUpdateReceiver,
            IntentFilter(StepTrackerService.ACTION_STEP_UPDATED),
            ContextCompat.RECEIVER_NOT_EXPORTED
        )

        if (stepCounterSensor != null || stepDetectorSensor != null) {
            val sm = sensorManager
            val sensor = stepCounterSensor ?: stepDetectorSensor
            if (sm != null && sensor != null) {
                sm.registerListener(this, sensor, SensorManager.SENSOR_DELAY_UI)
            }
        }
        restoreOngoingWorkout()
    }

    override fun onPause() {
        super.onPause()
        try {
            unregisterReceiver(stepUpdateReceiver)
        } catch (_: IllegalArgumentException) {
            // Receiver not registered
        }
        if (stepCounterSensor != null || stepDetectorSensor != null) {
            sensorManager?.unregisterListener(this)
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        handler.removeCallbacks(timerRunnable)
    }
}
