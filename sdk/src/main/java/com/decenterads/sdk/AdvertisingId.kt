package com.decenterads.sdk

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.os.IBinder
import android.os.Looper
import android.os.Parcel
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit

/** Reads the GAID from Google Play services over AIDL, so the play-services-ads library is not needed. */
internal object AdvertisingId {
    class Info(val id: String, val limitAdTracking: Boolean)

    private const val GMS_PACKAGE = "com.google.android.gms"
    private const val ACTION = "com.google.android.gms.ads.identifier.service.START"
    private const val DESCRIPTOR = "com.google.android.gms.ads.identifier.internal.IAdvertisingIdService"

    /** null: no Google Play services (e.g. Huawei, Amazon, an emulator without Google APIs) or no answer in time. */
    fun read(context: Context): Info? {
        check(Looper.myLooper() != Looper.getMainLooper()) { "AdvertisingId.read on the main thread" }
        try {
            context.packageManager.getPackageInfo(GMS_PACKAGE, 0)
        } catch (e: Exception) {
            return null
        }
        val queue = LinkedBlockingQueue<IBinder>(1)
        val connection = object : ServiceConnection {
            override fun onServiceConnected(name: ComponentName?, service: IBinder) {
                queue.offer(service)
            }

            override fun onServiceDisconnected(name: ComponentName?) {}
        }
        val intent = Intent(ACTION).setPackage(GMS_PACKAGE)
        return try {
            if (!context.bindService(intent, connection, Context.BIND_AUTO_CREATE)) return null
            val binder = queue.poll(2, TimeUnit.SECONDS) ?: return null
            Info(call(binder, 1) { it.readString() } ?: return null, call(binder, 2) { it.readInt() != 0 } ?: true)
        } catch (e: Exception) {
            null
        } finally {
            try {
                context.unbindService(connection)
            } catch (e: Exception) {
            }
        }
    }

    /** transact code 1: getId(), code 2: isLimitAdTrackingEnabled(boolean) */
    private fun <T> call(binder: IBinder, code: Int, read: (Parcel) -> T): T? {
        val data = Parcel.obtain()
        val reply = Parcel.obtain()
        return try {
            data.writeInterfaceToken(DESCRIPTOR)
            if (code == 2) data.writeInt(1)
            binder.transact(code, data, reply, 0)
            reply.readException()
            read(reply)
        } catch (e: Exception) {
            null
        } finally {
            data.recycle()
            reply.recycle()
        }
    }
}
