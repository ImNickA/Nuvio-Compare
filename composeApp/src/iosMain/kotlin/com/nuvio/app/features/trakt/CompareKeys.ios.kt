package com.nuvio.app.features.trakt

import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.alloc
import kotlinx.cinterop.get
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.ptr
import kotlinx.cinterop.refTo
import kotlinx.cinterop.reinterpret
import kotlinx.cinterop.value
import platform.CoreFoundation.*
import platform.Security.*
import platform.AuthenticationServices.ASWebAuthenticationSession
import platform.AuthenticationServices.ASWebAuthenticationPresentationContextProvidingProtocol
import platform.Foundation.NSURL
import platform.UIKit.UIApplication
import platform.UIKit.UIWindow
import platform.UIKit.UIWindowScene
import platform.UIKit.UISceneActivationStateForegroundActive
import platform.darwin.NSObject

@OptIn(ExperimentalForeignApi::class)
private object KeyStore {
    fun read(profileId: Int): String? = query(profileId) { query ->
        CFDictionarySetValue(query, kSecReturnData, kCFBooleanTrue)
        CFDictionarySetValue(query, kSecMatchLimit, kSecMatchLimitOne)
        memScoped {
            val result = alloc<CFTypeRefVar>()
            val status = SecItemCopyMatching(query, result.ptr)
            if (status == errSecItemNotFound) return@memScoped null
            check(status == errSecSuccess) { "Unable to read protected credentials (OSStatus $status)" }
            val data: CFDataRef = result.value?.reinterpret() ?: return@memScoped null
            try {
                val bytes = CFDataGetBytePtr(data) ?: return@memScoped null
                ByteArray(CFDataGetLength(data).toInt()) { bytes[it].toByte() }.decodeToString()
            } finally {
                CFRelease(data)
            }
        }
    }

    fun write(profileId: Int, value: String?) = query(profileId) { query ->
        if (value == null) {
            checkDelete(SecItemDelete(query))
        } else {
            val bytes = value.encodeToByteArray().toUByteArray()
            require(bytes.isNotEmpty())
            val data = CFDataCreate(null, bytes.refTo(0), bytes.size.toLong())
                ?: error("Unable to encode protected credentials")
            val attributes = dictionary()
            try {
                CFDictionarySetValue(attributes, kSecValueData, data)
                val update = SecItemUpdate(query, attributes)
                if (update == errSecItemNotFound) {
                    CFDictionarySetValue(query, kSecValueData, data)
                    CFDictionarySetValue(query, kSecAttrAccessible, kSecAttrAccessibleAfterFirstUnlockThisDeviceOnly)
                    val added = SecItemAdd(query, null)
                    check(added == errSecSuccess) { "Unable to save protected credentials (OSStatus $added)" }
                } else {
                    check(update == errSecSuccess) { "Unable to update protected credentials (OSStatus $update)" }
                }
            } finally {
                CFRelease(attributes)
                CFRelease(data)
            }
        }
    }

    fun clear() = query(null) { checkDelete(SecItemDelete(it)) }

    private fun checkDelete(status: Int) {
        check(status == errSecSuccess || status == errSecItemNotFound) { "Unable to clear protected credentials (OSStatus $status)" }
    }

    private fun dictionary(): CFMutableDictionaryRef =
        CFDictionaryCreateMutable(null, 0L, kCFTypeDictionaryKeyCallBacks.ptr, kCFTypeDictionaryValueCallBacks.ptr) ?: error("Unable to create credential query")

    private inline fun <T> query(profileId: Int?, block: (CFMutableDictionaryRef) -> T): T {
        val service = CFStringCreateWithCString(null, "app.nuvio.localcompare.traktclient", kCFStringEncodingUTF8)
            ?: error("Unable to encode credential service")
        val account = profileId?.let { CFStringCreateWithCString(null, "profile.$it", kCFStringEncodingUTF8) }
        val query = dictionary()
        try {
            CFDictionarySetValue(query, kSecClass, kSecClassGenericPassword)
            CFDictionarySetValue(query, kSecAttrService, service)
            account?.let { CFDictionarySetValue(query, kSecAttrAccount, it) }
            return block(query)
        } finally {
            CFRelease(query)
            account?.let { CFRelease(it) }
            CFRelease(service)
        }
    }
}

internal actual fun readCompareKeys(): String? = runCatching { KeyStore.read(0) }.getOrNull()
internal actual fun storeCompareKeys(value: String?) { KeyStore.write(0, value) }

// The original app also registers nuvio://. Keep the callback in Compare's own session.
private class TraktAnchor(private val window: UIWindow) : NSObject(),
    ASWebAuthenticationPresentationContextProvidingProtocol {
    override fun presentationAnchorForWebAuthenticationSession(session: ASWebAuthenticationSession): UIWindow = window
}

private var activeTraktSession: Pair<TraktAnchor, ASWebAuthenticationSession>? = null

internal actual fun openTraktSession(url: String): Boolean {
    require(url.startsWith("https://auth.trakt.tv/oauth/authorize?"))
    val window = UIApplication.sharedApplication.connectedScenes.filterIsInstance<UIWindowScene>()
        .firstOrNull { it.activationState == UISceneActivationStateForegroundActive && it.keyWindow != null }
        ?.keyWindow ?: error("No foreground window for Trakt")
    val anchor = TraktAnchor(window)
    val previous = activeTraktSession
    activeTraktSession = null
    previous?.second?.cancel()
    val session = ASWebAuthenticationSession(requireNotNull(NSURL.URLWithString(url)), "nuvio") { callback, _ ->
        if (activeTraktSession?.first === anchor) {
            activeTraktSession = null
            val result = callback?.absoluteString
            if (TraktAuthRepository.pendingAuthorizationUrl() == url) {
                if (result != null && result.startsWith("nuvio://auth/trakt?")) {
                    TraktAuthRepository.onAuthCallbackReceived(result)
                } else {
                    TraktAuthRepository.onCancelAuthorization()
                }
            }
        }
    }
    session.presentationContextProvider = anchor
    activeTraktSession = anchor to session
    if (!session.start()) {
        activeTraktSession = null
        error("Unable to start Trakt sign-in")
    }
    return true
}
