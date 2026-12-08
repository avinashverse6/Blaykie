package org.blaykie.nativeapp.csl

import org.blaykie.nativeapp.citation.processor.CitationCluster
import org.blaykie.nativeapp.docx.CitationAuthor
import org.blaykie.nativeapp.docx.CitationItem
import org.junit.Assert.*
import org.junit.Test
import org.mozilla.javascript.Context
import org.mozilla.javascript.ScriptableObject

/** Run the same document-wide script and rich-text parser used by the WebView host. */
class BundledStylesRhinoTest {
    private fun asset(name: String) = requireNotNull(javaClass.classLoader?.getResourceAsStream("csl/$name"))
        .bufferedReader(Charsets.UTF_8).use { it.readText() }

    private fun checkStyle(name: String) {
        val authors = listOf(CitationAuthor("Alex", "Smith"))
        // Reverse input order to check that the bibliography is sorted by title.
        val items = listOf(
            CitationItem("beta", "Beta", authors, "2020", itemType = "book", publisher = "Example Press"),
            CitationItem("alpha", "Alpha", authors, "2020", itemType = "book", publisher = "Example Press"),
        )
        val clusters = listOf(CitationCluster("page", listOf("beta"), page = "14"),
            CitationCluster("other", listOf("alpha")))
        val cx = Context.enter()
        try {
            cx.optimizationLevel = -1; cx.languageVersion = Context.VERSION_ES6
            val scope = cx.initStandardObjects()
            ScriptableObject.putProperty(scope, "styleXml", asset("$name.csl"))
            ScriptableObject.putProperty(scope, "localeXml", asset("locales-en-US.xml"))
            cx.evaluateString(scope, asset("citeproc.js"), "citeproc.js", 1, null)
            cx.evaluateString(scope, """
                var window=this; window.lookup={}; window.__cslLayoutDefined={hanging:false,line:false,entry:false};
                var data={style:String(styleXml),language:'en-US',primary:String(localeXml),fallback:String(localeXml)};
                ${CslLocaleScript.createEngine}
                window.engine.setOutputFormat('text');
            """, "setup", 1, null)
            val request = CslBibliography.request(items, clusters)
            val raw = cx.evaluateString(scope, "JSON.stringify((function(){${CslBibliography.script(request)}})())", "bibliography", 1, null).toString()
            val result = CslBibliography.parse(raw, items, clusters)
            assertEquals(name, listOf("alpha", "beta"), result.entries.map { it.itemIds.single() })
            assertTrue(name, result.citations[0].text.contains("2020b"))
            assertTrue(name, result.citations[0].text.contains("14"))
            assertTrue(name, result.citations[1].text.contains("2020a"))
            assertTrue(name, result.entries[0].runs.any { it.text.contains("Alpha") && it.italic })
            assertTrue(name, result.entries[1].runs.any { it.text.contains("Beta") && it.italic })
            assertTrue(name, result.entries[0].runs.joinToString("") { it.text }.contains("2020a"))
            assertTrue(name, result.entries[1].runs.joinToString("") { it.text }.contains("2020b"))
        } finally { Context.exit() }
    }

    @Test fun asaPageSortingDisambiguationAndItalics() = checkStyle("american-sociological-association")
    @Test fun chicagoPageSortingDisambiguationAndItalics() = checkStyle("chicago-author-date")
    @Test fun harvardPageSortingDisambiguationAndItalics() = checkStyle("harvard-cite-them-right")
}
