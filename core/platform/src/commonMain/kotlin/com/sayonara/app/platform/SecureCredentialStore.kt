package com.sayonara.app.platform

/** The API bearer token. The only secret a client keeps. */
interface SecureCredentialStore {
    suspend fun readToken(): String?
    suspend fun writeToken(token: String)
    suspend fun clearToken()
}

expect fun createSecureCredentialStore(): SecureCredentialStore
