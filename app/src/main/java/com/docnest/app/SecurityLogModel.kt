// SecurityLogModel.kt
package com.docnest.app

data class SecurityLogModel(
    val title: String,
    val timestamp: String,
    val status: String,
    val isSuccess: Boolean
)
