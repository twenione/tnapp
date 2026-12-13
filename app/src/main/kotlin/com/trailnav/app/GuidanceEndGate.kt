package com.trailnav.app

internal interface ServiceStopper {
    fun stopSelf()
}

internal class GuidanceEndGate(
    private val stopper: ServiceStopper,
) {
    enum class Request {
        BEGIN,
        STOP_NOW,
    }

    private var endStartId: Int? = null
    private var commandsSinceEnd = 0
    private var stopRequested = false

    val ending: Boolean
        get() = endStartId != null

    fun onEndRequested(startId: Int): Request {
        if (ending) {
            stopOnce()
            return Request.STOP_NOW
        }
        endStartId = startId
        commandsSinceEnd = 0
        stopRequested = false
        return Request.BEGIN
    }

    @Suppress("UNUSED_PARAMETER")
    fun onOtherCommand(startId: Int) {
        if (ending) commandsSinceEnd += 1
    }

    fun commandsSinceEnd(): Int = commandsSinceEnd

    fun onVoiceFinished() {
        stopOnce()
    }

    fun onTimeout() {
        stopOnce()
    }

    fun reset() {
        endStartId = null
        commandsSinceEnd = 0
        stopRequested = false
    }

    private fun stopOnce() {
        if (!ending || stopRequested) return
        stopRequested = true
        stopper.stopSelf()
    }
}
