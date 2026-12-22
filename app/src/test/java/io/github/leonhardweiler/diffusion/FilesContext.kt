package io.github.leonhardweiler.diffusion

import android.content.Context
import android.content.ContextWrapper
import java.io.File

class FilesContext(private val files: File) : ContextWrapper(null) {
    override fun getApplicationContext(): Context = this
    override fun getFilesDir() = files
}
