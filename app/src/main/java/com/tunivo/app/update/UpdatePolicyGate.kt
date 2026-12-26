package com.tunivo.app.update

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

sealed interface GateState {
    data object Open : GateState
    data class Locked(val lock: MandatoryLock) : GateState
}

/**
 * The single place that decides whether TUNIVO may be used (TUNIVO_API_CONTRACT.md section 3). The lock lives in
 * persistent storage, so it survives restarts, process death and going offline, and it never expires into an
 * unlock. It ends in exactly one way: the real installed package has a version code at or above the required one
 * and its signing identity is the official TUNIVO identity. A backend answer can raise a lock but never lower or
 * remove it: errors, older policy revisions and non-mandatory answers all leave it untouched.
 */
class UpdatePolicyGate(
    private val prefs: UpdatePreferences,
    private val installedVersionCode: () -> Long,
    private val onActivated: (MandatoryLock) -> Unit,
    private val now: () -> Long = System::currentTimeMillis,
    /** True when the installed package's signing certificate is the verified official one. */
    private val installedIdentityIsOfficial: () -> Boolean = { true },
) {
    private val _state = MutableStateFlow<GateState>(initialState())
    val state: StateFlow<GateState> = _state

    val isLocked: Boolean get() = _state.value is GateState.Locked

    private fun satisfied(lock: MandatoryLock) = installedVersionCode() >= lock.requiredVersionCode && installedIdentityIsOfficial()

    private fun initialState(): GateState {
        val lock = prefs.lock() ?: return GateState.Open
        return if (satisfied(lock)) GateState.Open else GateState.Locked(lock)
    }

    /** Called once at process start: a restored lock must stop restricted work before anything else can start it. */
    fun enforceIfLocked() {
        (reevaluate() as? Reevaluation.StillLocked)?.let { onActivated(it.lock) }
    }

    sealed interface Reevaluation {
        data object NoLock : Reevaluation
        data class StillLocked(val lock: MandatoryLock) : Reevaluation
        /** The installed version and identity now satisfy the stored requirement. */
        data class SatisfiedByInstall(val lock: MandatoryLock) : Reevaluation
    }

    /** Re-reads the real installed version code and identity against the stored requirement. */
    @Synchronized
    fun reevaluate(): Reevaluation {
        val lock = prefs.lock()
        if (lock == null) {
            _state.value = GateState.Open
            return Reevaluation.NoLock
        }
        if (satisfied(lock)) {
            prefs.clearLock()
            _state.value = GateState.Open
            return Reevaluation.SatisfiedByInstall(lock)
        }
        _state.value = GateState.Locked(lock)
        return Reevaluation.StillLocked(lock)
    }

    /**
     * Applies a mandatory policy. A stale (lower revision) policy is ignored; a policy that requires less than what
     * is already stored never weakens it. Returns true when this changed the app from usable to locked.
     */
    @Synchronized
    fun activate(manifest: UpdateManifest): Boolean {
        val existing = prefs.lock()
        val wasOpen = _state.value is GateState.Open
        val required = manifest.requiredVersionCode ?: manifest.latestVersionCode
        if (existing != null) {
            if (manifest.policyRevision < existing.policyRevision) return false
            if (required < existing.requiredVersionCode) return false
        }
        val lock = MandatoryLock(manifest, receivedAt = now(), activatedAt = existing?.activatedAt ?: now())
        prefs.saveLock(lock)
        _state.value = GateState.Locked(lock)
        if (wasOpen) onActivated(lock)
        return wasOpen
    }
}
