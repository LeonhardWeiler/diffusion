package io.github.leonhardweiler.diffusion.data.platform

import android.util.Log
import io.github.leonhardweiler.diffusion.MyApp
import io.github.leonhardweiler.diffusion.R
import io.github.leonhardweiler.diffusion.helper.removeFirstAndLastSlash
import io.github.leonhardweiler.diffusion.ui.model.FileExtension
import io.github.leonhardweiler.diffusion.utils.toResult
import java.io.InputStream
import java.nio.ByteBuffer
import java.nio.channels.FileChannel
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.Paths
import java.nio.file.StandardCopyOption.ATOMIC_MOVE
import java.nio.file.StandardCopyOption.REPLACE_EXISTING
import java.nio.file.StandardOpenOption.CREATE
import java.nio.file.StandardOpenOption.TRUNCATE_EXISTING
import java.nio.file.StandardOpenOption.WRITE
import java.nio.file.attribute.FileTime
import kotlin.Result.Companion.failure
import kotlin.Result.Companion.success
import kotlin.io.path.ExperimentalPathApi
import kotlin.io.path.createDirectories
import kotlin.io.path.createFile
import kotlin.io.path.createParentDirectories
import kotlin.io.path.deleteIfExists
import kotlin.io.path.deleteRecursively
import kotlin.io.path.exists
import kotlin.io.path.extension
import kotlin.io.path.fileSize
import kotlin.io.path.forEachDirectoryEntry
import kotlin.io.path.getLastModifiedTime
import kotlin.io.path.inputStream
import kotlin.io.path.isDirectory
import kotlin.io.path.isExecutable
import kotlin.io.path.isHidden
import kotlin.io.path.isSymbolicLink
import kotlin.io.path.listDirectoryEntries
import kotlin.io.path.name
import kotlin.io.path.pathString
import kotlin.io.path.readText
import kotlin.io.path.setLastModifiedTime

private const val TAG = "FileSystem"

private const val COPY_BYTES = 64 * 1024

sealed class NodeFs(
    open val path: String,
    open val fullName: String,
    protected val pathFs: Path = Paths.get(path)
) {
    fun fileSize(): Long = pathFs.fileSize()

    fun lastModifiedTime(): FileTime = pathFs.getLastModifiedTime()

    fun isHidden(): Boolean = pathFs.isHidden()

    fun isSym(): Boolean = pathFs.isSymbolicLink()

    fun exist(): Boolean = pathFs.exists()

    abstract fun delete(): Result<Unit>

    abstract fun create(): Result<Unit>

    fun moveTo(target: String): Result<Unit> = toResult {
        Paths.get(target).createParentDirectories()
        Files.move(pathFs, Paths.get(target))
    }

    class File(
        override val path: String,
        override val fullName: String,
        val extension: FileExtension,
    ) : NodeFs(path, fullName) {
        companion object {
            fun fromPath(path: String): File = Paths.get(path).toFileFs()
            fun fromPath(prefix: String, suffix: String): File =
                Paths.get(prefix).resolve(removeFirstAndLastSlash(suffix)).toFileFs()
        }

        override fun delete(): Result<Unit> = toResult { pathFs.deleteIfExists() }

        override fun create(): Result<Unit> = toResult {
            pathFs.createParentDirectories()
            pathFs.createFile()
        }

        /** Through [temp], which has to be on the same file system: a reader sees the old text or the new one. */
        fun write(text: String, temp: File): Result<Unit> = toResult {
            FileChannel.open(temp.pathFs, CREATE, WRITE, TRUNCATE_EXISTING).use { channel ->
                val bytes = ByteBuffer.wrap(text.toByteArray())
                while (bytes.hasRemaining()) channel.write(bytes)
                channel.force(true)
            }
            if (pathFs.isExecutable()) temp.pathFs.toFile().setExecutable(true)
            Files.move(temp.pathFs, pathFs, ATOMIC_MOVE, REPLACE_EXISTING)
        }

        /** All of [input], or null once [goesOn] says no to the size so far. */
        fun writeFrom(input: InputStream, goesOn: (size: Long) -> Boolean): Result<Unit?> = toResult {
            pathFs.createParentDirectories()
            FileChannel.open(pathFs, CREATE, WRITE, TRUNCATE_EXISTING).use { channel ->
                val buffer = ByteArray(COPY_BYTES)
                var size = 0L
                while (true) {
                    val read = input.read(buffer)
                    if (read < 0) break
                    size += read
                    if (!goesOn(size)) return@toResult null

                    val bytes = ByteBuffer.wrap(buffer, 0, read)
                    while (bytes.hasRemaining()) channel.write(bytes)
                }
                channel.force(true)
            }
        }

        fun setLastModifiedTime(timeMillis: Long): Result<Unit> =
            toResult { pathFs.setLastModifiedTime(FileTime.fromMillis(timeMillis)) }

        fun readText(): String = pathFs.readText()

        /** The first [bytes] of the text, without the character they may cut in half. */
        fun readHead(bytes: Int): String = pathFs.inputStream().use { input ->
            val head = ByteArray(bytes)
            var size = 0
            while (size < bytes) {
                val read = input.read(head, size, bytes - size)
                if (read < 0) break
                size += read
            }
            String(head, 0, size).let { if (size == bytes) it.trimEnd('\uFFFD') else it }
        }
    }

    class Folder(
        override val path: String,
        override val fullName: String,
    ) : NodeFs(path, fullName) {
        companion object {
            private const val TAG = "FolderFs"

            fun fromPath(path: String): Folder = Paths.get(path).toFolderFs()
            fun fromPath(prefix: String, suffix: String): Folder =
                Paths.get(prefix).resolve(removeFirstAndLastSlash(suffix)).toFolderFs()
        }

        fun isEmptyDirectory(): Result<Unit> {
            try {
                if (!pathFs.isDirectory()) {
                    return failure(Exception(MyApp.appModule.context.getString(R.string.error_path_not_directory)))
                }

                if (pathFs.listDirectoryEntries().isNotEmpty()) {
                    return failure(Exception(MyApp.appModule.context.getString(R.string.error_path_not_empty)))
                }
            } catch (e: Exception) {
                return failure(e)
            }
            return success(Unit)
        }

        suspend fun forEachNodeFs(fn: suspend (NodeFs) -> Unit) {
            try {
                pathFs.forEachDirectoryEntry { path ->
                    fn(path.toNodeFs())
                }
            } catch (e: Exception) {
                Log.e(TAG, "can't walk $path", e)
            }
        }

        fun createFile(name: String): Result<Unit> = toResult {
            pathFs.resolve(name).createFile()
        }

        @OptIn(ExperimentalPathApi::class)
        override fun delete(): Result<Unit> = toResult {
            pathFs.deleteRecursively()
        }

        override fun create(): Result<Unit> = toResult {
            pathFs.createDirectories()
        }
    }
}

private fun Path.toFolderFs() = NodeFs.Folder(path = pathString, fullName = name)

private fun Path.toFileFs() = NodeFs.File(
    path = pathString,
    fullName = name,
    extension = FileExtension.match(extension),
)

private fun Path.toNodeFs(): NodeFs = if (isDirectory()) toFolderFs() else toFileFs()
