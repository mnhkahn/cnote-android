package com.cyeam.cnote

import android.content.Context
import androidx.annotation.PluralsRes
import androidx.annotation.StringRes
import java.util.Locale

/**
 * Resolves localized Android string resources when running on Android,
 * and falls back to English defaults in pure JVM unit tests where no Context is available.
 */
object AppStrings {
    @Volatile
    private var appContext: Context? = null

    fun init(context: Context) {
        appContext = context.applicationContext
    }

    fun get(@StringRes resId: Int, fallback: String, vararg args: Any): String {
        val ctx = appContext
        return if (ctx != null) {
            if (args.isEmpty()) ctx.getString(resId) else ctx.getString(resId, *args)
        } else {
            if (args.isEmpty()) fallback else String.format(Locale.US, fallback, *args)
        }
    }

    fun quantity(@PluralsRes resId: Int, quantity: Int, fallbackOne: String, fallbackOther: String, vararg args: Any): String {
        val ctx = appContext
        return if (ctx != null) {
            ctx.resources.getQuantityString(resId, quantity, *args)
        } else {
            val template = if (quantity == 1) fallbackOne else fallbackOther
            String.format(Locale.US, template, *args)
        }
    }

    fun localizeNativeError(message: String?): String {
        if (message.isNullOrBlank()) return get(R.string.shared_core_panic, "Shared core encountered an error. Restart the app.")
        return when (message) {
            "Shared core encountered an error. Restart the app." -> get(R.string.shared_core_panic, message)
            "Invalid database directory." -> get(R.string.shared_core_db_dir_invalid, message)
            "Shared core is already open." -> get(R.string.shared_core_already_open, message)
            "Shared core is not open." -> get(R.string.shared_core_not_open, message)
            "Invalid legacy database path." -> get(R.string.legacy_db_path_invalid, message)
            "Legacy note database format was not recognized and was not migrated." -> get(R.string.legacy_db_unrecognized, message)
            "Legacy note migration failed. Original data was not modified." -> get(R.string.legacy_db_migration_failed, message)
            else -> message
        }
    }
}
