package dev.macroid.transport

import okhttp3.OkHttpClient
import java.util.concurrent.TimeUnit

internal object OkHttpClients {
    fun http(): OkHttpClient = harden(
        OkHttpClient.Builder()
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .writeTimeout(30, TimeUnit.SECONDS)
            .retryOnConnectionFailure(true)
            .build()
    )

    /** Read timeout 0 so idle WebSocket sessions are not killed by OkHttp. */
    fun webSocket(): OkHttpClient = harden(
        OkHttpClient.Builder()
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(0, TimeUnit.MILLISECONDS)
            .writeTimeout(30, TimeUnit.SECONDS)
            .retryOnConnectionFailure(true)
            .build()
    )

    /** Never follow redirects: Bearer tokens must not be replayed to a new URL. */
    fun harden(client: OkHttpClient): OkHttpClient = client.newBuilder()
        .followRedirects(false)
        .followSslRedirects(false)
        .build()
}
