package io.github.leonhardweiler.diffusion.helper

import android.content.Context
import android.widget.Toast
import androidx.annotation.StringRes
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

open class UiHelper(
    private val context: Context
) {
    private val mainScope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    open fun makeToast(text: String?, duration: Int = Toast.LENGTH_SHORT) {
        if (text == null) return
        mainScope.launch {
            Toast.makeText(context, text, duration).show()
        }
    }

    open fun getString(@StringRes resId: Int): String =
        context.getString(resId)

    open fun getString(@StringRes resId: Int, vararg formatArgs: Any?): String {
        return context.getString(resId, *formatArgs)
    }
}
