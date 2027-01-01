package org.academy.internal.client.app.music.ui

internal class AvatarSelection<T : Any>(private val placeholder: T, private val display: (T) -> Unit) {
    private var displayed = placeholder

    fun refresh(url: String?, lookup: (String) -> T?) {
        val next = if (url.isNullOrBlank()) placeholder else lookup(url) ?: placeholder
        if (next == displayed) return
        displayed = next
        display(next)
    }
}
