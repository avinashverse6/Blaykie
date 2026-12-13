package org.blaykie.nativeapp.csl

import org.blaykie.nativeapp.citation.processor.CitationCluster
import org.blaykie.nativeapp.docx.CitationAuthor
import org.blaykie.nativeapp.docx.CitationItem
import org.junit.Assert.*
import org.junit.Test
import org.mozilla.javascript.Context
import org.mozilla.javascript.ScriptableObject

/**
 * The locator, prefix, suffix and omit-author options travel through the shared render
 * script for every bundled CSL style, so each style prints its own abbreviation for the
 * preview, the inserted citation text and the export — all three must agree exactly.
 */
class CslOptionsRhinoTest {
    private fun asset(name: String) = requireNotNull(javaClass.classLoader?.getResourceAsStream("csl/$name")).bufferedReader().use { it.readText() }

    /** The sample item used across the option tests: Tagade & Thorat, 2020. */
    private val sample = CitationItem("TAGADE20", "Example",
        listOf(CitationAuthor("A", "Tagade"), CitationAuthor("B", "Thorat")), "2020")
    /** A second item with three authors: Nienkerke, Thorat & Patel, 2023. */
    private val three = CitationItem("NIENK23", "Collaborative citation practices",
        listOf(CitationAuthor("Anna", "Nienkerke"), CitationAuthor("Sara", "Thorat"), CitationAuthor("Ravi", "Patel")), "2023")

    private class Case(
        val key: String, val mode: String = "parenthetical", val page: String = "",
        val prefix: String = "", val label: String = "page", val suffix: String = "", val omitAuthor: Boolean = false,
    )

    private val baseCases = listOf(
        Case("page", page = "117"),
        Case("chapter", page = "3", label = "chapter"),
        Case("paragraph", page = "12", label = "paragraph"),
        Case("section", page = "4.2", label = "section"),
        Case("prefix", prefix = "see"),
        Case("suffix", suffix = "for details"),
        Case("omit", omitAuthor = true),
        Case("narrative", mode = "narrative"),
    )
    private val pairCases = listOf(Case("pair"), Case("pairSuffix", suffix = "for details"), Case("pairOmit", omitAuthor = true))

    private fun render(styleAsset: String, items: List<CitationItem>, c: Case): String {
        val records = items.map(CitationItemToCsl::convert)
        val request = CslRenderRequest(records, items.map { it.key }, c.page, c.prefix, c.label, c.suffix, c.omitAuthor)
        val cx = Context.enter()
        try {
            cx.optimizationLevel = -1; cx.languageVersion = Context.VERSION_ES6
            val scope = cx.initStandardObjects()
            ScriptableObject.putProperty(scope, "spikeStyle", asset(styleAsset))
            ScriptableObject.putProperty(scope, "spikeLocale", asset("locales-en-US.xml"))
            cx.evaluateString(scope, asset("citeproc.js"), "citeproc.js", 1, null)
            cx.evaluateString(scope, """var window=this; window.lookup={}; window.engine=new CSL.Engine({retrieveLocale:function(){return String(spikeLocale);},retrieveItem:function(id){return window.lookup[id];}},String(spikeStyle),'en-US'); window.engine.setOutputFormat('text');""", "setup", 1, null)
            val json = cx.evaluateString(scope, "JSON.stringify((function(){${CslRenderScript.body(request.toJson())}})())", "render", 1, null).toString()
            val result = CslRenderResponse.parse(json, records.size)
            return if (c.mode == "narrative") "${narrativeAuthor(result.author, result.andTerm, items.single().authors.size)} ${result.suppress}" else result.cluster
        } finally { Context.exit() }
    }

    private fun exportText(styleAsset: String, items: List<CitationItem>, c: Case): String {
        val clusters = listOf(CitationCluster("1", items.map { it.key }, c.mode, c.page, c.prefix, c.label, c.suffix, c.omitAuthor))
        val request = CslBibliography.request(items, clusters)
        val cx = Context.enter()
        try {
            cx.optimizationLevel = -1; cx.languageVersion = Context.VERSION_ES6
            val scope = cx.initStandardObjects()
            ScriptableObject.putProperty(scope, "spikeStyle", asset(styleAsset))
            ScriptableObject.putProperty(scope, "spikeLocale", asset("locales-en-US.xml"))
            cx.evaluateString(scope, asset("citeproc.js"), "citeproc.js", 1, null)
            cx.evaluateString(scope, """var window=this; window.lookup={}; window.__cslLayoutDefined={hanging:true,line:true,entry:true}; window.engine=new CSL.Engine({retrieveLocale:function(){return String(spikeLocale);},retrieveItem:function(id){return window.lookup[id];}},String(spikeStyle),'en-US'); window.engine.setOutputFormat('text');""", "setup", 1, null)
            val json = cx.evaluateString(scope, "JSON.stringify((function(){${CslBibliography.script(request)}})())", "bibliography", 1, null).toString()
            return CslBibliography.parse(json, items, clusters).citations.single().text
        } finally { Context.exit() }
    }

    private fun check(styleAsset: String, styleId: String,
                      sampleExpected: Map<String, String>, threeExpected: Map<String, String>, pairExpected: Map<String, String>) {
        for (c in baseCases) {
            assertEquals("$styleAsset sample ${c.key}", sampleExpected.getValue(c.key), render(styleAsset, listOf(sample), c))
            assertEquals("$styleAsset sample ${c.key} export", sampleExpected.getValue(c.key), exportText(styleAsset, listOf(sample), c))
            assertEquals("$styleAsset three ${c.key}", threeExpected.getValue(c.key), render(styleAsset, listOf(three), c))
            assertEquals("$styleAsset three ${c.key} export", threeExpected.getValue(c.key), exportText(styleAsset, listOf(three), c))
        }
        for (c in pairCases) {
            assertEquals("$styleAsset pair ${c.key}", pairExpected.getValue(c.key), render(styleAsset, listOf(sample, three), c))
            assertEquals("$styleAsset pair ${c.key} export", pairExpected.getValue(c.key), exportText(styleAsset, listOf(sample, three), c))
        }
        // The existing combination rules are unchanged: page and prefix need one item,
        // narrative needs one item, while a single-item citation takes page and prefix together.
        assertNotNull("$styleAsset narrative needs one item", citationRestriction(styleId, "narrative", 2, "", ""))
        assertNotNull("$styleAsset page needs one item", citationRestriction(styleId, "parenthetical", 2, "3", ""))
        assertNotNull("$styleAsset narrative prefix stays unverified", citationRestriction(styleId, "narrative", 1, "", "see"))
        assertNull(citationRestriction(styleId, "parenthetical", 1, "3", "see"))
    }

    @Test fun asaPrintsItsOwnLocatorTerms() = check(
        "american-sociological-association.csl", "http://www.zotero.org/styles/american-sociological-association",
        sampleExpected = mapOf(
            "page" to "(Tagade and Thorat 2020:117)",
            "chapter" to "(Tagade and Thorat 2020:3)",
            "paragraph" to "(Tagade and Thorat 2020:12)",
            "section" to "(Tagade and Thorat 2020:4.2)",
            "prefix" to "(see Tagade and Thorat 2020)",
            "suffix" to "(Tagade and Thorat 2020 for details)",
            "omit" to "(2020)",
            "narrative" to "Tagade and Thorat (2020)",
        ),
        threeExpected = mapOf(
            "page" to "(Nienkerke, Thorat, and Patel 2023:117)",
            "chapter" to "(Nienkerke, Thorat, and Patel 2023:3)",
            "paragraph" to "(Nienkerke, Thorat, and Patel 2023:12)",
            "section" to "(Nienkerke, Thorat, and Patel 2023:4.2)",
            "prefix" to "(see Nienkerke, Thorat, and Patel 2023)",
            "suffix" to "(Nienkerke, Thorat, and Patel 2023 for details)",
            "omit" to "(2023)",
            "narrative" to "Nienkerke, Thorat, and Patel (2023)",
        ),
        pairExpected = mapOf(
            "pair" to "(Nienkerke, Thorat, and Patel 2023; Tagade and Thorat 2020)",
            "pairSuffix" to "(Nienkerke, Thorat, and Patel 2023 for details; Tagade and Thorat 2020 for details)",
            "pairOmit" to "(2023; 2020)",
        ),
    )

    @Test fun chicagoAuthorDatePrintsItsOwnLocatorTerms() = check(
        "chicago-author-date.csl", "http://www.zotero.org/styles/chicago-author-date",
        sampleExpected = mapOf(
            "page" to "(Tagade and Thorat 2020, 117)",
            "chapter" to "(Tagade and Thorat 2020, chap. 3)",
            "paragraph" to "(Tagade and Thorat 2020, para. 12)",
            "section" to "(Tagade and Thorat 2020, sec. 4.2)",
            "prefix" to "(see Tagade and Thorat 2020)",
            "suffix" to "(Tagade and Thorat 2020 for details)",
            "omit" to "(2020)",
            "narrative" to "Tagade and Thorat (2020)",
        ),
        threeExpected = mapOf(
            "page" to "(Nienkerke et al. 2023, 117)",
            "chapter" to "(Nienkerke et al. 2023, chap. 3)",
            "paragraph" to "(Nienkerke et al. 2023, para. 12)",
            "section" to "(Nienkerke et al. 2023, sec. 4.2)",
            "prefix" to "(see Nienkerke et al. 2023)",
            "suffix" to "(Nienkerke et al. 2023 for details)",
            "omit" to "(2023)",
            "narrative" to "Nienkerke et al. (2023)",
        ),
        pairExpected = mapOf(
            "pair" to "(Tagade and Thorat 2020; Nienkerke et al. 2023)",
            "pairSuffix" to "(Tagade and Thorat 2020 for details; Nienkerke et al. 2023 for details)",
            "pairOmit" to "(2020; 2023)",
        ),
    )

    @Test fun harvardPrintsItsOwnLocatorTerms() = check(
        "harvard-cite-them-right.csl", "http://www.zotero.org/styles/harvard-cite-them-right",
        sampleExpected = mapOf(
            "page" to "(Tagade and Thorat, 2020, p. 117)",
            "chapter" to "(Tagade and Thorat, 2020, chap. 3)",
            "paragraph" to "(Tagade and Thorat, 2020, para. 12)",
            "section" to "(Tagade and Thorat, 2020, sec. 4.2)",
            "prefix" to "(see Tagade and Thorat, 2020)",
            "suffix" to "(Tagade and Thorat, 2020 for details)",
            "omit" to "(2020)",
            "narrative" to "Tagade and Thorat (2020)",
        ),
        threeExpected = mapOf(
            "page" to "(Nienkerke, Thorat and Patel, 2023, p. 117)",
            "chapter" to "(Nienkerke, Thorat and Patel, 2023, chap. 3)",
            "paragraph" to "(Nienkerke, Thorat and Patel, 2023, para. 12)",
            "section" to "(Nienkerke, Thorat and Patel, 2023, sec. 4.2)",
            "prefix" to "(see Nienkerke, Thorat and Patel, 2023)",
            "suffix" to "(Nienkerke, Thorat and Patel, 2023 for details)",
            "omit" to "(2023)",
            "narrative" to "Nienkerke, Thorat and Patel (2023)",
        ),
        pairExpected = mapOf(
            "pair" to "(Tagade and Thorat, 2020; Nienkerke, Thorat and Patel, 2023)",
            "pairSuffix" to "(Tagade and Thorat, 2020 for details; Nienkerke, Thorat and Patel, 2023 for details)",
            "pairOmit" to "(2020; 2023)",
        ),
    )
}
