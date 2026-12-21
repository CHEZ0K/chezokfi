package com.quackify.backend.core.auth

object AccountEpoch {
    private val epoch = java.util.concurrent.atomic.AtomicLong(0)
    fun current(): Long = epoch.get()
    fun advance(): Long = epoch.incrementAndGet()
}
