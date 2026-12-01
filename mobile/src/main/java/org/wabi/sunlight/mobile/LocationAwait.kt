package org.wabi.sunlight.mobile
import com.google.android.gms.location.FusedLocationProviderClient
import com.google.android.gms.tasks.Task
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
suspend fun <T> Task<T>.awaitCompat(): T = suspendCancellableCoroutine { c -> addOnSuccessListener { if(c.isActive)c.resume(it) }; addOnFailureListener { if(c.isActive)c.resumeWithException(it) } }
