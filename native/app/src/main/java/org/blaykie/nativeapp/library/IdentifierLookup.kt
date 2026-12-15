package org.blaykie.nativeapp.library

import kotlinx.serialization.json.*
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import org.blaykie.nativeapp.crossref.*
import org.blaykie.nativeapp.zotero.blaykieUserAgent
import java.io.IOException
import java.util.concurrent.TimeUnit
import javax.xml.parsers.DocumentBuilderFactory
import org.w3c.dom.Element

internal enum class IdSource(val service: String) {
    DOI("Crossref"), ISBN("Open Library"), PMID("Europe PMC"), ARXIV("arXiv")
}
internal class Identifier(val source: IdSource, val value: String)

internal fun validIsbn(value: String): Boolean = when {
    value.matches(Regex("97[89][0-9]{10}")) ->
        value.mapIndexed { index, ch -> ch.digitToInt() * if (index % 2 == 0) 1 else 3 }.sum() % 10 == 0
    value.matches(Regex("[0-9]{9}[0-9X]")) ->
        value.mapIndexed { index, ch -> (10 - index) * (if (ch == 'X') 10 else ch.digitToInt()) }.sum() % 11 == 0
    else -> false
}

internal fun identify(raw: String): Identifier? {
    val text = raw.trim().takeIf { it.length in 1..512 } ?: return null
    canonicalDoi(text)?.takeIf { it.matches(Regex("10[.][0-9]{4,9}/[^?\\s#]+")) }?.let { return Identifier(IdSource.DOI, it) }
    val isbn = text.replaceFirst(Regex("(?i)^isbn(?:-1[03])? *:? *"), "").replace("-", "").replace(" ", "").uppercase()
    if (validIsbn(isbn)) return Identifier(IdSource.ISBN, isbn)
    val pmid = text.replaceFirst(Regex("(?i)^(?:pmid *:? *|https?://pubmed[.]ncbi[.]nlm[.]nih[.]gov/)"), "").removeSuffix("/")
    if (pmid.matches(Regex("[1-9][0-9]{0,8}"))) return Identifier(IdSource.PMID, pmid)
    val arxiv = text.replaceFirst(Regex("(?i)^(arxiv *: *|https?://arxiv[.]org/(abs|pdf)/)"), "").removeSuffix(".pdf")
    if (arxiv.matches(Regex("(?:[0-9]{4}[.][0-9]{4,5}|[a-zA-Z.-]+/[0-9]{7})(?:v[1-9][0-9]*)?")))
        return Identifier(IdSource.ARXIV, arxiv)
    return null
}

internal class LookupResult(val draft: ItemDraft? = null, val error: String? = null)
private val metadataHttp by lazy {
    OkHttpClient.Builder().followRedirects(false).followSslRedirects(false)
        .callTimeout(20, TimeUnit.SECONDS).build()
}

// Public metadata requests never share the authenticated Zotero client.
internal fun lookupReference(id: Identifier, crossref: () -> CrossrefClient): LookupResult {
    val service = id.source.service
    return try {
        val draft = if (id.source == IdSource.DOI) {
            when (val result = crossref().fetch(id.value)) {
                is CrossrefResult.Success -> crossrefToDraft(result.work)
                is CrossrefResult.NotFound -> null
                is CrossrefResult.HttpError -> return LookupResult(error = "Crossref lookup failed: HTTP ${result.status}")
                is CrossrefResult.Malformed -> return LookupResult(error = "Crossref returned invalid data.")
                else -> throw IOException()
            }
        } else {
            val url = when (id.source) {
                IdSource.ISBN -> "https://openlibrary.org/api/books".toHttpUrl().newBuilder()
                    .addQueryParameter("bibkeys", "ISBN:${id.value}").addQueryParameter("format","json").addQueryParameter("jscmd","data")
                IdSource.PMID -> "https://www.ebi.ac.uk/europepmc/webservices/rest/search".toHttpUrl().newBuilder()
                    .addQueryParameter("query", "EXT_ID:${id.value} AND SRC:MED").addQueryParameter("format","json")
                    .addQueryParameter("resultType","core").addQueryParameter("pageSize","1")
                IdSource.ARXIV -> "https://export.arxiv.org/api/query".toHttpUrl().newBuilder().addQueryParameter("id_list", id.value)
                else -> error("Invalid identifier")
            }.build()
            val request = Request.Builder().url(url).header("User-Agent", blaykieUserAgent()).build()
            metadataHttp.newCall(request).execute().use { response ->
                if (response.code == 404) return LookupResult(error = "No match in $service.")
                if (!response.isSuccessful) return LookupResult(error = "$service lookup failed: HTTP ${response.code}")
                val source = response.body?.source() ?: throw IOException()
                if (source.request(1_048_577L)) return LookupResult(error = "$service response was too large.")
                parseMetadata(id, source.readUtf8())
            }
        }
        if (draft == null || draft.title.isBlank()) LookupResult(error = "No matching record in $service.")
        else LookupResult(draft)
    } catch (_: IOException) {
        LookupResult(error = "$service lookup failed. Check your connection.")
    } catch (_: Exception) {
        LookupResult(error = "$service returned invalid data.")
    }
}

private fun JsonObject.str(field: String) = (get(field) as? JsonPrimitive)?.contentOrNull.orEmpty().trim()
private fun JsonObject.rows(field: String) = (get(field) as? JsonArray).orEmpty().filterIsInstance<JsonObject>()
private fun Element.textOf(tag: String) = getElementsByTagNameNS("*", tag).item(0)?.textContent.orEmpty()
    .trim().replace(Regex("\\s+"), " ")

internal fun parseMetadata(id: Identifier, body: String): ItemDraft? {
    val creators = mutableListOf<DraftCreator>()
    if (id.source == IdSource.ARXIV) {
        // Reject declarations before parsing; the feed needs no DTD, external entities or XInclude.
        require(!body.contains("<!", ignoreCase = true) && '\u0000' !in body)
        val factory = DocumentBuilderFactory.newInstance().apply { isNamespaceAware = true }
        val doc = factory.newDocumentBuilder().parse(org.xml.sax.InputSource(body.reader()))
        val entry = doc.getElementsByTagNameNS("*", "entry").item(0) as? Element ?: return null
        val returned = entry.textOf("id").substringAfter("/abs/", "")
        if (returned != id.value && returned.replace(Regex("v[0-9]+$"), "") != id.value) return null
        val authors = entry.getElementsByTagNameNS("*", "author")
        repeat(authors.length) {
            val name = (authors.item(it) as Element).textOf("name")
            if (name.isNotBlank()) creators.add(DraftCreator(name = name))
        }
        return ItemDraft("preprint", linkedMapOf(), creators).withFields(
            "title" to entry.textOf("title"), "repository" to "arXiv", "date" to entry.textOf("published").take(10),
            "url" to "https://arxiv.org/abs/$returned", "abstractNote" to entry.textOf("summary"),
            "DOI" to entry.textOf("doi"), "archiveID" to returned)
    }
    val root = Json.parseToJsonElement(body).jsonObject
    if (id.source == IdSource.ISBN) {
        val book = root["ISBN:${id.value}"] as? JsonObject ?: return null
        book.rows("authors").forEach { creators.add(DraftCreator(name = it.str("name"))) }
        val title = listOf(book.str("title"), book.str("subtitle")).filter(String::isNotEmpty).joinToString(": ")
        return ItemDraft("book", linkedMapOf(), creators).withFields("ISBN" to id.value, "title" to title,
            "date" to book.str("publish_date"), "publisher" to book.rows("publishers").firstOrNull()?.str("name").orEmpty())
    }
    val paper = root["resultList"]?.jsonObject?.rows("result")?.firstOrNull() ?: return null
    if (paper.str("id") != id.value || paper.str("source") != "MED") return null
    paper["authorList"]?.jsonObject?.rows("author")?.forEach {
        creators.add(if (it.str("lastName").isEmpty()) DraftCreator(name = it.str("fullName"))
            else DraftCreator(it.str("firstName"), it.str("lastName")))
    }
    val journal = paper["journalInfo"] as? JsonObject
    return ItemDraft("journalArticle", linkedMapOf(), creators).withFields(
        "title" to paper.str("title"), "date" to paper.str("pubYear"), "DOI" to paper.str("doi"),
        "pages" to paper.str("pageInfo"), "volume" to journal?.str("volume").orEmpty(),
        "issue" to journal?.str("issue").orEmpty(), "publicationTitle" to journal?.get("journal")?.jsonObject?.str("title").orEmpty(),
        "extra" to "PMID: ${id.value}", "url" to "https://pubmed.ncbi.nlm.nih.gov/${id.value}/")
}
