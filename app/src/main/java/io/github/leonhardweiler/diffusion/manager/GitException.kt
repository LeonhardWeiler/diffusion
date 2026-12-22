package io.github.leonhardweiler.diffusion.manager

import java.net.ConnectException
import java.net.NoRouteToHostException
import java.net.SocketException
import java.net.SocketTimeoutException
import java.net.UnknownHostException

enum class GitExceptionType {
    RepoAlreadyInit,
    RepoNotInit,
    MergeConflict,
    UnresolvedConflict,
    NetworkUnreachable,
    Other
}

private const val LOGGED_FRAMES = 10

class GitException(
    val type: GitExceptionType,
    message: String?
) : Exception(getMessage(type, message)) {
    companion object {
        private fun getMessage(
            type: GitExceptionType,
            message: String?
        ): String? =
            message ?: if (type != GitExceptionType.Other) type.name else null
    }

    constructor(message: String) : this(GitExceptionType.Other, message)
    constructor(type: GitExceptionType) : this(type, null)
}

/** A refused key and a missing network both arrive as a TransportException. */
internal fun isNetworkFailure(e: Throwable): Boolean {
    var cause: Throwable? = e

    while (cause != null) {
        when (cause) {
            is UnknownHostException,
            is ConnectException,
            is NoRouteToHostException,
            is SocketTimeoutException,
            is SocketException,
                -> return true
        }
        cause = cause.cause.takeIf { it != cause }
    }

    return false
}

/** For the log: JGit writes the remote url into the messages of its exceptions. */
internal fun withoutMessages(e: Throwable): String =
    generateSequence(e) { it.cause }.joinToString("\ncaused by ") { cause ->
        cause.stackTrace.take(LOGGED_FRAMES)
            .fold(cause.javaClass.name) { text, frame -> "$text\n    at $frame" }
    }

internal fun detail(e: Throwable): String =
    e.message?.takeIf { it.isNotBlank() } ?: e::class.java.simpleName
