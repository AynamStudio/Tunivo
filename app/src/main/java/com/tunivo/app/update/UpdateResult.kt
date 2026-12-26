package com.tunivo.app.update

enum class CheckFailure { OFFLINE, TIMEOUT, SERVER, RATE_LIMITED, INVALID_RESPONSE, DISABLED }

/** Outcome of one update check. A failure never changes enforcement state in either direction. */
sealed interface UpdateResult {
    data object UpToDate : UpdateResult
    data class OptionalAvailable(val manifest: UpdateManifest) : UpdateResult
    data class MandatoryRequired(val manifest: UpdateManifest, val newlyLocked: Boolean) : UpdateResult
    data class Failed(val reason: CheckFailure, val detail: String? = null) : UpdateResult
}

enum class CheckTrigger { LAUNCH, FOREGROUND, MANUAL, BACKGROUND, PUSH, RETRY }
