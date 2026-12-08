package com.ma.tugasku

import android.Manifest
import android.app.DatePickerDialog
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.util.Log
import android.view.LayoutInflater
import android.view.View
import android.widget.ImageButton
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.Toast
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.chip.ChipGroup
import com.google.android.material.floatingactionbutton.FloatingActionButton
import com.google.android.material.textfield.TextInputEditText
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.ListenerRegistration
import com.google.firebase.messaging.FirebaseMessaging
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale

class MainActivity : AppCompatActivity() {

    private enum class Filter { ALL, PENDING, DONE }

    private lateinit var auth: FirebaseAuth
    private lateinit var db: FirebaseFirestore
    private lateinit var adapter: TaskAdapter

    // allTasks = semua data dari listener; yang tampil = hasil filter di sisi aplikasi
    private val allTasks = mutableListOf<Task>()
    private var currentFilter = Filter.ALL
    private var taskListener: ListenerRegistration? = null

    private lateinit var rvTasks: RecyclerView
    private lateinit var tvEmptyState: TextView
    private lateinit var progressBar: ProgressBar
    private lateinit var tvUserEmail: TextView
    private lateinit var btnLogout: ImageButton
    private lateinit var fabAddTask: FloatingActionButton
    private lateinit var chipGroupFilter: ChipGroup

    private val dateFormat = SimpleDateFormat("dd MMM yyyy", Locale("id", "ID"))

    // Izin runtime POST_NOTIFICATIONS (Android 13+)
    private val notificationPermissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            if (!granted) {
                Toast.makeText(this, "Izin notifikasi ditolak, pengingat tidak akan muncul", Toast.LENGTH_LONG).show()
            }
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        auth = FirebaseAuth.getInstance()
        val currentUser = auth.currentUser
        if (currentUser == null) {
            navigateToLogin()
            return
        }

        setContentView(R.layout.activity_main)

        ViewCompat.setOnApplyWindowInsetsListener(findViewById(R.id.main)) { v, insets ->
            val systemBars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            v.setPadding(systemBars.left, systemBars.top, systemBars.right, systemBars.bottom)
            insets
        }

        db = FirebaseFirestore.getInstance()

        tvUserEmail = findViewById(R.id.tvUserEmail)
        btnLogout = findViewById(R.id.btnLogout)
        rvTasks = findViewById(R.id.rvTasks)
        tvEmptyState = findViewById(R.id.tvEmptyState)
        progressBar = findViewById(R.id.progressBar)
        fabAddTask = findViewById(R.id.fabAddTask)
        chipGroupFilter = findViewById(R.id.chipGroupFilter)

        tvUserEmail.text = currentUser.email

        btnLogout.setOnClickListener {
            taskListener?.remove()
            auth.signOut()
            Toast.makeText(this, "Berhasil logout", Toast.LENGTH_SHORT).show()
            navigateToLogin()
        }

        setupRecyclerView()
        setupFilter()
        listenToTasks(currentUser.uid)

        fabAddTask.setOnClickListener { showTaskDialog(null) }

        requestNotificationPermission()
        fetchFCMToken()
    }

    override fun onDestroy() {
        super.onDestroy()
        taskListener?.remove()
    }

    // ---------- FCM ----------

    private fun requestNotificationPermission() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS)
            != PackageManager.PERMISSION_GRANTED
        ) {
            notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    private fun fetchFCMToken() {
        FirebaseMessaging.getInstance().token.addOnCompleteListener { task ->
            if (task.isSuccessful) {
                Log.i("FCMToken", "=== FCM TOKEN SUCCESS ===")
                Log.i("FCMToken", task.result ?: "Token null")
                Log.i("FCMToken", "=========================")
            } else {
                Log.e("FCMToken", "=== FCM TOKEN FAILED ===", task.exception)
            }
        }
    }

    // ---------- Daftar & filter ----------

    private fun setupRecyclerView() {
        adapter = TaskAdapter(
            tasks = emptyList(),
            onToggleDone = { task, isDone -> toggleDone(task, isDone) },
            onEditClick = { task -> showTaskDialog(task) },
            onDeleteClick = { task -> confirmDeleteTask(task) }
        )
        rvTasks.layoutManager = LinearLayoutManager(this)
        rvTasks.adapter = adapter
    }

    private fun setupFilter() {
        chipGroupFilter.setOnCheckedStateChangeListener { _, checkedIds ->
            currentFilter = when (checkedIds.firstOrNull()) {
                R.id.chipPending -> Filter.PENDING
                R.id.chipDone -> Filter.DONE
                else -> Filter.ALL
            }
            applyFilter()
        }
    }

    // Tugas rumah 2: filter dilakukan di sisi aplikasi dari data yang sudah diterima listener
    private fun applyFilter() {
        val filtered = when (currentFilter) {
            Filter.ALL -> allTasks
            Filter.PENDING -> allTasks.filter { !it.isDone }
            Filter.DONE -> allTasks.filter { it.isDone }
        }
        adapter.updateData(filtered)

        if (filtered.isEmpty()) {
            tvEmptyState.text = when (currentFilter) {
                Filter.ALL -> "Belum ada tugas.\nKetuk tombol + untuk menambah tugas."
                Filter.PENDING -> "Tidak ada tugas yang belum selesai. Mantap!"
                Filter.DONE -> "Belum ada tugas yang selesai."
            }
            tvEmptyState.visibility = View.VISIBLE
            rvTasks.visibility = View.GONE
        } else {
            tvEmptyState.visibility = View.GONE
            rvTasks.visibility = View.VISIBLE
        }
    }

    // ---------- Firestore realtime ----------

    private fun listenToTasks(userId: String) {
        progressBar.visibility = View.VISIBLE
        taskListener = db.collection("tasks")
            .whereEqualTo("userId", userId)
            .addSnapshotListener { snapshot, error ->
                progressBar.visibility = View.GONE
                if (error != null) {
                    Log.e("TugasKu", "Listener error", error)
                    Toast.makeText(this, "Error memuat data: ${error.message}", Toast.LENGTH_SHORT).show()
                    return@addSnapshotListener
                }

                if (snapshot != null) {
                    allTasks.clear()
                    for (doc in snapshot.documents) {
                        val task = doc.toObject(Task::class.java)
                        if (task != null) {
                            task.id = doc.id
                            allTasks.add(task)
                        }
                    }
                    // Belum selesai di atas, lalu deadline terdekat; urut di sisi aplikasi
                    allTasks.sortWith(compareBy<Task> { it.isDone }.thenBy { it.deadline })
                    applyFilter()
                }
            }
    }

    private fun toggleDone(task: Task, isDone: Boolean) {
        db.collection("tasks").document(task.id)
            .update("isDone", isDone)
            .addOnFailureListener { e ->
                Toast.makeText(this, "Gagal memperbarui status: ${e.message}", Toast.LENGTH_SHORT).show()
            }
    }

    private fun showTaskDialog(taskToEdit: Task?) {
        val dialogView = LayoutInflater.from(this).inflate(R.layout.dialog_task, null)
        val tvDialogTitle = dialogView.findViewById<TextView>(R.id.tvDialogTitle)
        val etTitle = dialogView.findViewById<TextInputEditText>(R.id.etTitle)
        val etCourse = dialogView.findViewById<TextInputEditText>(R.id.etCourse)
        val etDeadline = dialogView.findViewById<TextInputEditText>(R.id.etDeadline)

        var selectedDeadline = 0L
        val isEditMode = taskToEdit != null
        if (taskToEdit != null) {
            tvDialogTitle.text = "Edit Tugas"
            etTitle.setText(taskToEdit.title)
            etCourse.setText(taskToEdit.course)
            selectedDeadline = taskToEdit.deadline
            etDeadline.setText(dateFormat.format(selectedDeadline))
        } else {
            tvDialogTitle.text = "Tambah Tugas Baru"
        }

        etDeadline.setOnClickListener {
            val cal = Calendar.getInstance()
            if (selectedDeadline != 0L) cal.timeInMillis = selectedDeadline
            DatePickerDialog(
                this,
                { _, year, month, day ->
                    val picked = Calendar.getInstance()
                    picked.set(year, month, day, 23, 59, 0)
                    selectedDeadline = picked.timeInMillis
                    etDeadline.setText(dateFormat.format(selectedDeadline))
                    etDeadline.error = null
                },
                cal.get(Calendar.YEAR), cal.get(Calendar.MONTH), cal.get(Calendar.DAY_OF_MONTH)
            ).show()
        }

        val dialog = AlertDialog.Builder(this)
            .setView(dialogView)
            .setPositiveButton(if (isEditMode) "Simpan" else "Tambah", null)
            .setNegativeButton("Batal", null)
            .create()

        dialog.setOnShowListener {
            val positiveBtn = dialog.getButton(AlertDialog.BUTTON_POSITIVE)
            positiveBtn.setOnClickListener {
                val title = etTitle.text.toString().trim()
                val course = etCourse.text.toString().trim()

                if (title.isEmpty()) {
                    etTitle.error = "Judul tidak boleh kosong"
                    return@setOnClickListener
                }
                if (selectedDeadline == 0L) {
                    etDeadline.error = "Pilih deadline terlebih dahulu"
                    return@setOnClickListener
                }

                val currentUserId = auth.currentUser?.uid ?: return@setOnClickListener

                if (taskToEdit != null) {
                    // Update
                    val updatedData = mapOf(
                        "title" to title,
                        "course" to course,
                        "deadline" to selectedDeadline
                    )
                    db.collection("tasks").document(taskToEdit.id)
                        .update(updatedData)
                        .addOnSuccessListener {
                            Toast.makeText(this, "Tugas berhasil diperbarui!", Toast.LENGTH_SHORT).show()
                            dialog.dismiss()
                        }
                        .addOnFailureListener { e ->
                            Toast.makeText(this, "Gagal memperbarui: ${e.message}", Toast.LENGTH_SHORT).show()
                        }
                } else {
                    // Create
                    val newTask = Task(
                        userId = currentUserId,
                        title = title,
                        course = course,
                        deadline = selectedDeadline,
                        isDone = false,
                        createdAt = System.currentTimeMillis()
                    )
                    db.collection("tasks")
                        .add(newTask)
                        .addOnSuccessListener {
                            Toast.makeText(this, "Tugas berhasil ditambahkan!", Toast.LENGTH_SHORT).show()
                            dialog.dismiss()
                        }
                        .addOnFailureListener { e ->
                            Toast.makeText(this, "Gagal menambahkan: ${e.message}", Toast.LENGTH_SHORT).show()
                        }
                }
            }
        }
        dialog.show()
    }

    private fun confirmDeleteTask(task: Task) {
        AlertDialog.Builder(this)
            .setTitle("Hapus Tugas")
            .setMessage("Apakah Anda yakin ingin menghapus tugas '${task.title}'?")
            .setPositiveButton("Hapus") { _, _ ->
                db.collection("tasks").document(task.id)
                    .delete()
                    .addOnSuccessListener {
                        Toast.makeText(this, "Tugas dihapus!", Toast.LENGTH_SHORT).show()
                    }
                    .addOnFailureListener { e ->
                        Toast.makeText(this, "Gagal menghapus: ${e.message}", Toast.LENGTH_SHORT).show()
                    }
            }
            .setNegativeButton("Batal", null)
            .show()
    }

    private fun navigateToLogin() {
        val intent = Intent(this, LoginActivity::class.java)
        intent.flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK
        startActivity(intent)
        finish()
    }
}
