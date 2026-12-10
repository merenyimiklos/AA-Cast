package hu.tukor.aacast

import android.content.ContentProvider
import android.content.ContentValues
import android.net.Uri
import android.os.Binder
import android.os.Bundle
import hu.tukor.aacast.connection.ShellGate

class ShellBinderProvider : ContentProvider() {

    override fun onCreate() = true

    override fun call(method: String, arg: String?, extras: Bundle?): Bundle? {
        if (Binder.getCallingUid() != SHELL_UID) throw SecurityException("Only the shell may call this")
        if (method == METHOD) extras?.getBinder(KEY_BINDER)?.let(ShellGate::onBinderReceived)
        return null
    }

    override fun query(uri: Uri, projection: Array<out String>?, selection: String?, selectionArgs: Array<out String>?, sortOrder: String?) = null

    override fun getType(uri: Uri): String? = null

    override fun insert(uri: Uri, values: ContentValues?): Uri? = null

    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?) = 0

    override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?) = 0

    companion object {
        const val AUTHORITY = "hu.tukor.aacast.shell"
        const val METHOD = "binder"
        const val KEY_BINDER = "binder"
        private const val SHELL_UID = 2000
    }
}
