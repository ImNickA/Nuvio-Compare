package com.nuvio.app.features.trakt

internal expect fun readCompareKeys(): String?
internal expect fun storeCompareKeys(value: String?)

internal object CompareTrakt {
    private val saved = kotlinx.coroutines.flow.MutableStateFlow(readCompareKeys())
    val id get() = saved.value?.substringBefore(':') ?: TraktConfig.CLIENT_ID
    val secret get() = saved.value?.substringAfter(':') ?: TraktConfig.CLIENT_SECRET
    fun update(value: String?) {
        storeCompareKeys(value)
        saved.value = value
    }
}

internal expect fun openTraktSession(url: String): Boolean
