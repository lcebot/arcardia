package io.github.lcebot.arcardia.module

import android.content.ContentProvider
import android.content.ContentValues
import android.database.Cursor
import android.net.Uri
import android.os.Bundle

/**
 * Where the hooks in the NFC service report to. A provider call reaches the app without binding a
 * service, starting its process if needed. Only the NFC service is heard: the provider is exported,
 * and the system vouches for the calling package, which must be one of the NFC service's.
 */
class ReportProvider : ContentProvider() {
    override fun onCreate(): Boolean = true

    override fun call(method: String, arg: String?, extras: Bundle?): Bundle? {
        if (callingPackage !in ModuleProtocol.NFC_PACKAGES || extras == null) return null
        when (method) {
            ModuleProtocol.METHOD_ARMED ->
                Module.onArmed(extras.getLong(ModuleProtocol.EXTRA_SEQ, -1), extras.getInt(ModuleProtocol.EXTRA_NCI, -1))
            ModuleProtocol.METHOD_SUBSTITUTED ->
                extras.getString(ModuleProtocol.EXTRA_PMM)?.let(Module::onSubstituted)
        }
        return null
    }

    override fun query(uri: Uri, projection: Array<out String>?, selection: String?, selectionArgs: Array<out String>?, sortOrder: String?): Cursor? = null

    override fun getType(uri: Uri): String? = null

    override fun insert(uri: Uri, values: ContentValues?): Uri? = null

    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int = 0

    override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?): Int = 0
}
