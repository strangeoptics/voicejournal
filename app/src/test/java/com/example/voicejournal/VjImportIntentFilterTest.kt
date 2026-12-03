package com.example.voicejournal

import com.example.voicejournal.util.ShareExportHelper
import com.example.voicejournal.util.VjFileProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.w3c.dom.Element
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory

class VjImportIntentFilterTest {

    private data class ParsedIntentFilter(
        val actions: Set<String>,
        val categories: Set<String>,
        val schemes: Set<String>,
        val hosts: Set<String>,
        val mimeTypes: Set<String>,
        val pathConstraints: Set<String>
    ) {
        val hasPathConstraint: Boolean get() = pathConstraints.isNotEmpty()
    }

    private fun locateManifest(): File {
        val candidates = listOf(
            File("src/main/AndroidManifest.xml"),
            File("app/src/main/AndroidManifest.xml")
        )
        return candidates.firstOrNull { it.isFile }
            ?: error("Could not locate AndroidManifest.xml from ${File(".").absolutePath}")
    }

    private fun parseManifest(): Element {
        val factory = DocumentBuilderFactory.newInstance().apply {
            isNamespaceAware = true
        }
        return factory.newDocumentBuilder().parse(locateManifest()).documentElement
    }

    private fun Element.androidAttr(localName: String): String? {
        val ns = getAttributeNS("http://schemas.android.com/apk/res/android", localName)
        return ns.takeIf { it.isNotEmpty() } ?: getAttribute("android:$localName").takeIf { it.isNotEmpty() }
    }

    private fun parseImportActivityFilters(): List<ParsedIntentFilter> {
        val root = parseManifest()
        val activities = root.getElementsByTagName("activity")
        var importActivity: Element? = null
        for (i in 0 until activities.length) {
            val el = activities.item(i) as Element
            if (el.androidAttr("name") == ".ui.screens.importexport.ImportActivity") {
                importActivity = el
                break
            }
        }
        checkNotNull(importActivity) { "ImportActivity not found in AndroidManifest.xml" }

        val filters = mutableListOf<ParsedIntentFilter>()
        val filterNodes = importActivity.getElementsByTagName("intent-filter")
        for (i in 0 until filterNodes.length) {
            val filterEl = filterNodes.item(i) as Element
            val actions = mutableSetOf<String>()
            val categories = mutableSetOf<String>()
            val schemes = mutableSetOf<String>()
            val hosts = mutableSetOf<String>()
            val mimeTypes = mutableSetOf<String>()
            val paths = mutableSetOf<String>()

            val children = filterEl.childNodes
            for (j in 0 until children.length) {
                val child = children.item(j) as? Element ?: continue
                when (child.tagName) {
                    "action" -> child.androidAttr("name")?.let(actions::add)
                    "category" -> child.androidAttr("name")?.let(categories::add)
                    "data" -> {
                        child.androidAttr("scheme")?.let(schemes::add)
                        child.androidAttr("host")?.let(hosts::add)
                        child.androidAttr("mimeType")?.let(mimeTypes::add)
                        listOf("path", "pathPrefix", "pathSuffix", "pathPattern", "pathAdvancedPattern")
                            .mapNotNull { attr -> child.androidAttr(attr)?.let { "$attr=$it" } }
                            .forEach(paths::add)
                    }
                }
            }

            filters += ParsedIntentFilter(
                actions = actions,
                categories = categories,
                schemes = schemes,
                hosts = hosts,
                mimeTypes = mimeTypes,
                pathConstraints = paths
            )
        }
        return filters
    }

    @Test
    fun vjFileProvider_reportsDedicatedMimeTypeForVjExtensions() {
        assertEquals(
            ShareExportHelper.VJ_MIME_TYPE,
            VjFileProvider.resolveMimeType("VoiceJournal_Export.vj", "application/octet-stream")
        )
        assertEquals(
            ShareExportHelper.VJ_MIME_TYPE,
            VjFileProvider.resolveMimeType("BACKUP.VJ", "application/octet-stream")
        )
        assertEquals(
            "application/json",
            VjFileProvider.resolveMimeType("journal.json", "application/json")
        )
        assertEquals(
            "application/octet-stream",
            VjFileProvider.resolveMimeType(null, "application/octet-stream")
        )
    }

    @Test
    fun manifest_registersVjFileProviderForSharedExports() {
        val root = parseManifest()
        val providers = root.getElementsByTagName("provider")
        var found = false
        for (i in 0 until providers.length) {
            val provider = providers.item(i) as Element
            if (provider.androidAttr("authorities") == "\${applicationId}.fileprovider") {
                assertEquals(".util.VjFileProvider", provider.androidAttr("name"))
                assertEquals("false", provider.androidAttr("exported"))
                assertEquals("true", provider.androidAttr("grantUriPermissions"))
                found = true
            }
        }
        assertTrue("Expected VjFileProvider registration in AndroidManifest.xml", found)
    }

    @Test
    fun importActivity_matchesOpaqueMessengerViewIntents() {
        val filters = parseImportActivityFilters()
        val requiredMimeTypes = listOf(
            "application/vj",
            "application/x-vj",
            "application/octet-stream",
            "application/json"
        )

        for (mime in requiredMimeTypes) {
            val matchesOpaqueContentUri = filters.any { filter ->
                "android.intent.action.VIEW" in filter.actions &&
                    "android.intent.category.DEFAULT" in filter.categories &&
                    "android.intent.category.BROWSABLE" in filter.categories &&
                    "content" in filter.schemes &&
                    !filter.hasPathConstraint &&
                    mime in filter.mimeTypes
            }
            assertTrue(
                "Expected ACTION_VIEW filter for opaque content:// URI with mimeType=$mime",
                matchesOpaqueContentUri
            )
        }
    }

    @Test
    fun importActivity_matchesMessengerShareIntentsWithoutDataUriConstraints() {
        val filters = parseImportActivityFilters()

        // ACTION_SEND carries URI in EXTRA_STREAM with intent.data == null, so no ACTION_SEND filter
        // may declare scheme/host/path constraints (otherwise Android never matches it).
        val sendFilters = filters.filter { "android.intent.action.SEND" in it.actions }
        assertTrue("Expected at least one ACTION_SEND intent-filter", sendFilters.isNotEmpty())
        sendFilters.forEach { filter ->
            assertTrue("ACTION_SEND filter must not declare schemes", filter.schemes.isEmpty())
            assertTrue("ACTION_SEND filter must not declare hosts", filter.hosts.isEmpty())
            assertFalse("ACTION_SEND filter must not declare path constraints", filter.hasPathConstraint)
        }

        val requiredSendMimeTypes = listOf(
            "application/vj",
            "application/x-vj",
            "application/octet-stream",
            "application/json"
        )
        for (mime in requiredSendMimeTypes) {
            assertTrue(
                "Expected ACTION_SEND filter supporting mimeType=$mime",
                sendFilters.any { mime in it.mimeTypes && "android.intent.category.DEFAULT" in it.categories }
            )
        }
    }

    @Test
    fun importActivity_avoidsUnscopedWildcardOrPlainTextOrInsecureSchemes() {
        val filters = parseImportActivityFilters()

        filters.forEach { filter ->
            assertFalse("http scheme must not be exposed", "http" in filter.schemes)
            assertFalse("https scheme must not be exposed", "https" in filter.schemes)
            assertFalse("file scheme must not be exposed", "file" in filter.schemes)

            if (!filter.hasPathConstraint) {
                assertFalse(
                    "Unscoped */* would pollute Open With / Share choosers for all file types",
                    "*/*" in filter.mimeTypes
                )
                assertFalse(
                    "Unscoped text/plain would pollute Share / Open With choosers for plain text",
                    "text/plain" in filter.mimeTypes
                )
            }
        }
    }
}
