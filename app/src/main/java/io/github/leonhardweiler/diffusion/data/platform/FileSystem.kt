package io.github.leonhardweiler.diffusion.data.platform

import android.util.Log
import io.github.leonhardweiler.diffusion.MyApp
import io.github.leonhardweiler.diffusion.R
import io.github.leonhardweiler.diffusion.helper.removeFirstAndLastSlash
import io.github.leonhardweiler.diffusion.ui.model.FileExtension
import io.github.leonhardweiler.diffusion.utils.toResult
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

sealed class NodeFs(
    open val path: String,
    open val fullName: String,
    protected val pathFs: Path = Paths.get(path)
) {
    fun fileSize(): Long {
        return pathFs.fileSize()
    }

    fun lastModifiedTime(): FileTime {
        return pathFs.getLastModifiedTime()
    }

    fun isHidden(): Boolean {
        return pathFs.isHidden()
    }

    fun isSym(): Boolean {
        return pathFs.isSymbolicLink()
    }

    fun exist(): Boolean {
        return pathFs.exists()
    }

    abstract fun delete(): Result<Unit>

    abstract fun create(): Result<Unit>

    class File(
        override val path: String,
        override val fullName: String,
        val extension: FileExtension,
    ) : NodeFs(path, fullName) {
        companion object {
            fun fromPath(path: String): File = Paths.get(path).toFileFs()
            fun fromPath(prefix: String, suffix: String): File {
                return Paths.get(prefix).resolve(removeFirstAndLastSlash(suffix)).toFileFs()
            }
        }

        override fun delete(): Result<Unit> {
            return toResult { pathFs.deleteIfExists() }
        }

        override fun create(): Result<Unit> {
            return toResult {
                pathFs.createParentDirectories()
                pathFs.createFile()
            }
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

        fun setLastModifiedTime(timeMillis: Long): Result<Unit> {
            return toResult { pathFs.setLastModifiedTime(FileTime.fromMillis(timeMillis)) }
        }

        fun readText(): String {
            return pathFs.readText()
        }

        fun moveTo(target: String): Result<Unit> {
            return toResult {
                Paths.get(target).createParentDirectories()
                Files.move(pathFs, Paths.get(target))
            }
        }
    }

    class Folder(
        override val path: String,
        override val fullName: String,
    ) : NodeFs(path, fullName) {
        companion object {
            private const val TAG = "FolderFs"

            fun fromPath(path: String): Folder = Paths.get(path).toFolderFs()
            fun fromPath(prefix: String, suffix: String): Folder {
                return Paths.get(prefix).resolve(removeFirstAndLastSlash(suffix)).toFolderFs()
            }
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

        fun createFile(name: String): Result<Unit> {
            return toResult {
                pathFs.resolve(name).createFile()
            }
        }

        fun moveTo(target: String): Result<Unit> {
            return toResult {
                Paths.get(target).createParentDirectories()
                Files.move(pathFs, Paths.get(target))
            }
        }

        @OptIn(ExperimentalPathApi::class)
        override fun delete(): Result<Unit> {
            return toResult {
                pathFs.deleteRecursively()
            }
        }

        override fun create(): Result<Unit> {
            return toResult {
                pathFs.createDirectories()
            }
        }
    }
}

private fun Path.toFolderFs(): NodeFs.Folder {
    return NodeFs.Folder(
        fullName = this.name,
        path = this.pathString
    )
}

private fun Path.toFileFs(): NodeFs.File {
    val extension = this.extension.run {
        FileExtension.match(this)
    }

    return NodeFs.File(
        fullName = this.name,
        path = this.pathString,
        extension = extension
    )
}

private fun Path.toNodeFs(): NodeFs {
    return if (this.isDirectory()) {
        this.toFolderFs()
    } else {
        this.toFileFs()
    }
}
