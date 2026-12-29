package com.example.data.cloud

import android.util.Log
import com.google.firebase.Firebase
import com.google.firebase.auth.auth
import com.google.firebase.firestore.FirebaseFirestoreException
import org.json.JSONArray
import org.json.JSONObject

enum class OperationType(val value: String) {
    CREATE("create"),
    UPDATE("update"),
    DELETE("delete"),
    LIST("list"),
    GET("get"),
    WRITE("write"),
}

internal fun handleFirestoreError(
    exception: Throwable,
    operationType: OperationType,
    path: String?,
) {
    val user = runCatching { Firebase.auth.currentUser }.getOrNull()
    val providerInfo = JSONArray().apply {
        user?.providerData?.forEach { info ->
            put(
                JSONObject().apply {
                    put("providerId", info.providerId)
                    put("email", info.email)
                },
            )
        }
    }
    val authInfo = JSONObject().apply {
        put("userId", user?.uid)
        put("email", user?.email)
        put("emailVerified", user?.isEmailVerified)
        put("providerInfo", providerInfo)
    }
    val code = (exception as? FirebaseFirestoreException)?.code?.name ?: "UNKNOWN"
    val payload = JSONObject().apply {
        put("error", exception.message ?: exception.javaClass.simpleName)
        put("code", code)
        put("operationType", operationType.value)
        put("path", path)
        put("authInfo", authInfo)
    }
    Log.e("FirestoreError", payload.toString(), exception)
}

internal fun userFacingFirestoreError(exception: Throwable): String {
    return when ((exception as? FirebaseFirestoreException)?.code) {
        FirebaseFirestoreException.Code.PERMISSION_DENIED ->
            "Нет доступа к облачной библиотеке. Повторите вход через Google."
        FirebaseFirestoreException.Code.UNAVAILABLE ->
            "Нет связи с сервером. Изменения сохранены локально."
        FirebaseFirestoreException.Code.UNAUTHENTICATED ->
            "Сессия истекла. Войдите в аккаунт Google снова."
        FirebaseFirestoreException.Code.RESOURCE_EXHAUSTED ->
            "Превышен лимит запросов. Попробуйте чуть позже."
        else -> exception.message?.takeIf { it.isNotBlank() }
            ?: "Не удалось синхронизироваться с облаком"
    }
}
