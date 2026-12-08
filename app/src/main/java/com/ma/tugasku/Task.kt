package com.ma.tugasku

import com.google.firebase.firestore.DocumentId
import com.google.firebase.firestore.PropertyName

data class Task(
    // Diisi otomatis dari ID dokumen saat dibaca, tidak ditulis sebagai field
    @DocumentId var id: String = "",
    var title: String = "",
    var course: String = "",
    var deadline: Long = 0L,
    // Tanpa @PropertyName, Firestore memetakan properti "isDone" menjadi field "done"
    @get:PropertyName("isDone") @set:PropertyName("isDone") var isDone: Boolean = false,
    var userId: String = "",
    var createdAt: Long = System.currentTimeMillis()
)
