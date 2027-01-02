/*
 * JustReadMe - modifications to Episteme Reader.
 * Copyright (C) 2026 Mulka
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU Affero General Public License as
 * published by the Free Software Foundation, either version 3 of the
 * License, or (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU Affero General Public License for more details.
 *
 * You should have received a copy of the GNU Affero General Public License
 * along with this program.  If not, see <https://www.gnu.org/licenses/>.
 */
package com.aryan.reader.webimport

import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element
import org.jsoup.nodes.TextNode
import java.net.URL
import java.util.IdentityHashMap
import kotlin.math.ceil
import kotlin.math.max

internal class NovelChapterLink(val title: String, val url: String)

/**
 * A parsed table-of-contents page.
 *
 * [weakTitle] / [weakAuthor] mark values that were only a page-level guess (the `<title>` tag, a
 * site-wide `meta[name=author]`) instead of real per-work metadata. A chapter-index page is often
 * just a list of links, so a chapter page may know better (see [NovelImporter.fetchNovelToc]).
 */
internal data class NovelToc(
    val title: String,
    val author: String,
    val coverUrl: String?,
    val chapters: List<NovelChapterLink>,
    val weakTitle: Boolean,
    val weakAuthor: Boolean,
    /** `<html lang>` of the TOC page, used as a language fallback for Latin-script novels. */
    val htmlLang: String?,
    /** The site only answered to a real browser render; chapter downloads should render first. */
    val rendered: Boolean = false,
    /** The site lists the newest chapter first (already turned around in [chapters]). */
    val newestFirst: Boolean = false,
    /** Tag, class and id of the element holding the list, to find it again on further pages. */
    val listKey: String = "",
    /** Next page of a chapter list that is split over several pages. */
    val nextPage: String? = null,
)

internal class NovelTocPage(val chapters: List<NovelChapterLink>, val nextPage: String?)

internal class WorkMetadata(val title: String?, val author: String?)

/**
 * Heuristic chapter-list extraction for web-novel table-of-contents pages
 * (Kotlin port of Readest's `services/novel/chapterList.ts`).
 *
 * Works on the RAW page HTML parsed by Jsoup; nothing is executed or loaded.
 */
internal object NovelTocParser {
    /** Fewer links than this is not a chapter list. */
    private const val MIN_CHAPTER_LINKS = 5

    /**
     * The chosen container must hold at least this fraction of all chapter-like links on the page.
     * "Latest chapters" sidebars (a handful of links) fail the bar; the full list passes; when the
     * full list is split across siblings the common parent wins instead.
     */
    private const val CONTAINER_COVERAGE = 0.8

    private val CHAPTER_TEXT_PATTERNS = listOf(
        // Traditional forms too (節, 話, 萬, 兩); some sites number chapters as 页/頁.
        Regex("第[\\s\\u3000]*[0-9０-９零〇一二三四五六七八九十百千万萬两兩]+[\\s\\u3000]*[章节節回卷集部篇话話页頁]"),
        Regex("\\bchapter\\s*[0-9]+", RegexOption.IGNORE_CASE),
        Regex("\\bch\\.?\\s*[0-9]+\\b", RegexOption.IGNORE_CASE),
        Regex("\\bepisode\\s*[0-9]+", RegexOption.IGNORE_CASE),
        Regex("^[0-9]+\\s*[、.．:：\\-]"),
    )

    /** Blood decides (chapter.blood); the patterns are the fallback. */
    fun isChapterText(text: String): Boolean =
        NativeFetch.chapterInfo(text)?.let { it and BLOOD_CHAPTER != 0L }
            ?: CHAPTER_TEXT_PATTERNS.any { it.containsMatchIn(text) }

    private const val BLOOD_CHAPTER = 1L shl 32
    private const val BLOOD_NUMBER = 1L shl 33

    private val DIGITS = Regex("[0-9]+")

    private class LinkEntry(
        val el: Element,
        val text: String,
        val url: String,
        val path: String,
        val template: String,
    )

    private fun parse(html: String, pageUrl: String): Document = Jsoup.parse(html, pageUrl)

    // ------------------------------------------------------------------ link collection

    /** Collapse digit runs so `/book/1/482.html` and `/book/1/7.html` compare equal. */
    private fun hrefTemplate(url: URL): String =
        "${url.protocol}://${url.authority}" + url.path.replace(DIGITS, "#")

    private fun collectLinks(doc: Document, pageUrl: String): List<LinkEntry> {
        val self = pageUrl.substringBefore('#')
        val entries = ArrayList<LinkEntry>()
        for (el in doc.select("a[href]")) {
            val raw = el.attr("href").trim()
            if (raw.isEmpty() || raw.startsWith("#")) continue
            val abs = el.absUrl("href")
            if (abs.isEmpty()) continue
            val parsed = try {
                URL(abs)
            } catch (e: Exception) {
                continue
            }
            if (parsed.protocol != "http" && parsed.protocol != "https") continue
            val text = el.text().trim()
            if (text.isEmpty()) continue
            val url = abs.substringBefore('#')
            if (url == self) continue
            entries.add(LinkEntry(el, text, url, parsed.path, hrefTemplate(parsed)))
        }
        return entries
    }

    private fun majorityTemplate(entries: List<LinkEntry>): Pair<String, Int>? {
        val counts = LinkedHashMap<String, Int>()
        for (entry in entries) counts[entry.template] = (counts[entry.template] ?: 0) + 1
        var best: Pair<String, Int>? = null
        for ((template, count) in counts) {
            if (best == null || count > best.second) best = template to count
        }
        return best
    }

    /**
     * The deepest element containing at least [CONTAINER_COVERAGE] of the chapter-like links:
     * tight enough to exclude sidebars, wide enough to span a list split across columns.
     */
    private fun findChapterContainer(candidates: List<LinkEntry>): Element? {
        val counts = IdentityHashMap<Element, Int>()
        for (entry in candidates) {
            var node: Element? = entry.el.parent()
            while (node != null && node !is Document) {
                counts[node] = (counts[node] ?: 0) + 1
                node = node.parent()
            }
        }
        val threshold = max(MIN_CHAPTER_LINKS, ceil(CONTAINER_COVERAGE * candidates.size).toInt())
        var container: Element? = null
        var containerDepth = -1
        for ((el, count) in counts) {
            if (count < threshold) continue
            val depth = el.parents().size
            if (depth > containerDepth) {
                container = el
                containerDepth = depth
            }
        }
        return container
    }

    private fun isInside(el: Element, container: Element): Boolean {
        var node: Element? = el
        while (node != null) {
            if (node === container) return true
            node = node.parent()
        }
        return false
    }

    // ------------------------------------------------------------------ ordering

    private val CN_DIGITS = mapOf(
        '零' to 0, '〇' to 0, '一' to 1, '二' to 2, '两' to 2, '兩' to 2, '三' to 3, '四' to 4,
        '五' to 5, '六' to 6, '七' to 7, '八' to 8, '九' to 9,
    )
    private val CN_UNITS = mapOf('十' to 10, '百' to 100, '千' to 1000)

    /** 第一百零一 → 101, 第一萬零二 → 10002. */
    private fun parseChineseNumber(numeral: String): Int {
        var total = 0
        var section = 0
        var digit = 0
        for (ch in numeral) {
            val d = CN_DIGITS[ch]
            val unit = CN_UNITS[ch]
            when {
                d != null -> digit = d
                unit != null -> {
                    section += (if (digit == 0) 1 else digit) * unit
                    digit = 0
                }
                ch == '万' || ch == '萬' -> {
                    total += (section + digit) * 10000
                    section = 0
                    digit = 0
                }
            }
        }
        return total + section + digit
    }

    private val CN_CHAPTER_NUMBER = Regex("第[\\s\\u3000]*([0-9]+|[零〇一二三四五六七八九十百千万萬两兩]+)")
    private val LATIN_CHAPTER_NUMBER = Regex("(?:\\bchapter|\\bch\\.?|\\bepisode)\\s*([0-9]+)", RegexOption.IGNORE_CASE)
    private val LEADING_NUMBER = Regex("^([0-9]+)\\s*[、.．:：\\-]")
    private val LAST_PATH_DIGITS = Regex("([0-9]+)(?=[^0-9]*$)")

    /**
     * Chapter number in the title (the last 第N, arabic or Chinese, so 第一卷 第六章 reads 6), else
     * the last digit run in the URL path. Used only to detect newest-first ordering.
     */
    private fun chapterNumber(entry: LinkEntry): Int? {
        NativeFetch.chapterInfo(entry.text)?.let { info ->
            if (info and BLOOD_NUMBER != 0L) return (info and 0xFFFFFFFFL).toInt()
            return LAST_PATH_DIGITS.find(entry.path)?.groupValues?.get(1)?.toIntOrNull()
        }
        // Full-width digits (第１２頁) read as ASCII.
        val text = buildString {
            for (c in entry.text) append(if (c in '０'..'９') (c.code - 0xFEE0).toChar() else c)
        }
        val numeral = CN_CHAPTER_NUMBER.findAll(text).lastOrNull()?.groupValues?.get(1)
        if (numeral != null) {
            return if (numeral[0] in '0'..'9') numeral.toIntOrNull() else parseChineseNumber(numeral)
        }
        val numbered = LATIN_CHAPTER_NUMBER.find(text)?.groupValues?.get(1)
            ?: LEADING_NUMBER.find(text)?.groupValues?.get(1)
        if (numbered != null) return numbered.toIntOrNull()
        return LAST_PATH_DIGITS.find(entry.path)?.groupValues?.get(1)?.toIntOrNull()
    }

    /** Newest-first lists read backwards: reverse when numbers mostly descend. */
    private fun orderChapters(entries: List<LinkEntry>): List<LinkEntry> {
        var descending = 0
        var ascending = 0
        var prev: Int? = null
        for (entry in entries) {
            val num = chapterNumber(entry)
            val before = prev
            if (num != null && before != null) {
                if (num < before) descending++ else if (num > before) ascending++
            }
            if (num != null) prev = num
        }
        return if (descending > ascending) entries.asReversed() else entries
    }

    // ------------------------------------------------------------------ metadata

    private fun metaContent(doc: Document, selectors: List<String>): String? {
        for (selector in selectors) {
            val content = doc.selectFirst(selector)?.attr("content")?.trim()
            if (!content.isNullOrEmpty()) return content
        }
        return null
    }

    private val TITLE_TAG_SPLIT = Regex("\\s*[|_｜]\\s*|\\s+[-–—]\\s+")
    private val TITLE_TAG_SUFFIX = Regex("(最新章节列表|最新章节|章节列表|章节目录|全文阅读|无弹窗)+$")

    /** "斗破苍穹最新章节_笔趣阁" → "斗破苍穹"; "Title - Read Online" → "Title". */
    private fun cleanTitleTag(raw: String): String {
        val first = raw.split(TITLE_TAG_SPLIT).firstOrNull()?.trim().orEmpty().ifEmpty { raw.trim() }
        return first.replace(TITLE_TAG_SUFFIX, "").trim()
    }

    /** Meta tags that name the work itself, as opposed to the page or the site. */
    private val WORK_TITLE_META = listOf(
        "meta[property=\"og:novel:book_name\"]",
        "meta[property=\"og:title\"]",
        "meta[name=\"twitter:title\"]",
    )
    private val WORK_AUTHOR_META = listOf(
        "meta[property=\"og:novel:author\"]",
        "meta[property=\"books:author\"]",
    )

    private val AUTHOR_LABEL = Regex("(?:作者|著者)\\s*[:：]\\s*")

    /**
     * Field labels that sit right after the byline on the same line. The flattened text runs them
     * into the name with no separator ("作者：五月不行" immediately followed by "日期：2026-08-24"),
     * so the labels worth cutting at are named here.
     */
    private val NEXT_FIELD_LABEL = Regex("(?:日期|时间|更新|状态|字数|分类|类别|类型|标签|来源|最新)\\s*[:：]")
    private val AUTHOR_SEPARATOR = Regex("[\\s，,。；;、|/]")

    /** A byline name runs up to the first separator; whitespace included. */
    private fun cleanAuthorName(raw: String): String {
        val field = raw.trim().split(AUTHOR_SEPARATOR).firstOrNull().orEmpty()
        return field.split(NEXT_FIELD_LABEL).firstOrNull().orEmpty().take(32)
    }

    private fun collectTextNodes(el: Element, out: MutableList<String>) {
        for (child in el.childNodes()) {
            when (child) {
                is TextNode -> out.add(child.wholeText)
                is Element -> collectTextNodes(child, out)
                else -> Unit
            }
        }
    }

    /**
     * The writer's name from an on-page byline. Walks text nodes instead of matching the flattened
     * body text, so the name can be read out of the link that usually wraps it
     * (`作者：<a>NAME</a></span>日期：…`) without the neighbouring field bleeding into it.
     */
    private fun bylineAuthor(doc: Document): String? {
        val body = doc.body()
        val texts = ArrayList<String>()
        collectTextNodes(body, texts)
        var i = 0
        while (i < texts.size) {
            val text = texts[i]
            val label = AUTHOR_LABEL.find(text)
            if (label != null) {
                var name = cleanAuthorName(text.substring(label.range.last + 1))
                if (name.isEmpty()) {
                    // The label can end its own node, with the name in a following one. Only the
                    // first non-blank node can be the name: anything past it is the next field.
                    var ahead = i + 1
                    while (ahead < texts.size) {
                        val candidate = texts[ahead].trim()
                        if (candidate.isEmpty()) {
                            ahead++
                            continue
                        }
                        name = cleanAuthorName(candidate)
                        break
                    }
                    i = ahead
                }
                if (name.isNotEmpty()) return name
            }
            i++
        }
        return null
    }

    private class Metadata(
        val title: String,
        val author: String,
        val coverUrl: String?,
        val weakTitle: Boolean,
        val weakAuthor: Boolean,
    )

    private fun extractMetadata(doc: Document, pageUrl: String): Metadata {
        val workTitle = metaContent(doc, WORK_TITLE_META)
        val title = workTitle
            ?: cleanTitleTag(doc.title()).ifEmpty { null }
            ?: URL(pageUrl).host

        // `meta[name=author]` is routinely set site-wide (to the operator, not the writer), so it
        // counts as a guess rather than work metadata.
        val workAuthor = metaContent(doc, WORK_AUTHOR_META)
        val author = workAuthor
            ?: metaContent(doc, listOf("meta[name=\"author\"]"))
            ?: bylineAuthor(doc)
            ?: ""

        val rawCover = metaContent(doc, listOf("meta[property=\"og:image\"]"))
        var coverUrl: String? = null
        if (rawCover != null) {
            coverUrl = try {
                val resolved = URL(URL(pageUrl), rawCover)
                if (resolved.protocol == "http" || resolved.protocol == "https") resolved.toString() else null
            } catch (e: Exception) {
                null // unparseable cover URL: the cover is optional
            }
        }
        return Metadata(title, author, coverUrl, weakTitle = workTitle == null, weakAuthor = workAuthor == null)
    }

    /** Headings a chapter page uses for the work title and the writer's byline. */
    private val WORK_TITLE_HEADINGS = listOf("h1[class*=title]", "h2[class*=title]")
    private val WORK_AUTHOR_HEADINGS = listOf("[class*=byline]", "[rel=author]", "[class*=author]")

    private fun headingText(doc: Document, selectors: List<String>): String? {
        for (selector in selectors) {
            val text = doc.selectFirst(selector)?.text()?.trim()
            // A heading naming the chapter ("Chapter 7") describes this page, not the work.
            if (!text.isNullOrEmpty() && !isChapterText(text)) return text
        }
        return null
    }

    /**
     * Work title and author as advertised by a single chapter page. Chapter pages usually carry
     * the real per-work metadata even when the index page is nothing but a list of links, so this
     * backfills what the index couldn't say. A `null` field means "no better answer than the index
     * already had", notably the site-wide `meta[name=author]`, which is deliberately not consulted.
     */
    fun parseWorkMetadata(html: String, pageUrl: String = ""): WorkMetadata {
        val doc = parse(html, pageUrl)
        val titleTag = cleanTitleTag(doc.title())
        return WorkMetadata(
            title = metaContent(doc, WORK_TITLE_META)
                ?: headingText(doc, WORK_TITLE_HEADINGS)
                ?: titleTag.takeIf { it.isNotEmpty() && !isChapterText(it) },
            author = metaContent(doc, WORK_AUTHOR_META)
                ?: headingText(doc, WORK_AUTHOR_HEADINGS)?.replace(Regex("^by\\s+", RegexOption.IGNORE_CASE), ""),
        )
    }

    // ------------------------------------------------------------------ entry point

    /**
     * Parses a web-novel TOC page into title/author/cover metadata plus an ordered chapter list.
     * Returns `null` when the page doesn't look like a chapter list (fewer than
     * [MIN_CHAPTER_LINKS] chapter-like links).
     */
    fun parseChapterList(html: String, pageUrl: String): NovelToc? {
        val doc = parse(html, pageUrl)
        // webnovel.com names its chapters freely and groups them in volumes: guessing by title loses
        // most of them, so its pages get their own rule.
        webnovelBookId(pageUrl)?.let { return parseWebnovelCatalog(doc, pageUrl, it) }
        val links = collectLinks(doc, pageUrl)

        // Chapter-like links: recognizable chapter titles, or, when titles carry no numbers
        // ("Prologue", "The End"), the page's dominant href template.
        var candidates = links.filter { isChapterText(it.text) }
        if (candidates.size < MIN_CHAPTER_LINKS) {
            val majority = majorityTemplate(links)
            if (majority == null || majority.second < MIN_CHAPTER_LINKS) return null
            candidates = links.filter { it.template == majority.first }
        }

        val container = findChapterContainer(candidates) ?: return null
        val roots = withSiblingLists(container, candidates)

        // Keep the container's chapter-like links in document order; also admit same-template
        // links whose titles didn't match (a "Prologue" row inside a numbered list). Dedup by URL.
        val candidateSet = candidates.toHashSet()
        val template = majorityTemplate(candidates)?.first
        // Addresses with a title slug per chapter share no template, only the folder.
        val folder = candidates.groupingBy { folderOf(it.path) }.eachCount().maxByOrNull { it.value }?.key.orEmpty()
        val seen = HashSet<String>()
        val contained = ArrayList<LinkEntry>()
        for (entry in links) {
            if (roots.none { isInside(entry.el, it) }) continue
            val sameFolder = folder.isNotEmpty() && folderOf(entry.path) == folder
            if (!candidateSet.contains(entry) && entry.template != template && !sameFolder) continue
            if (!seen.add(entry.url)) continue
            contained.add(entry)
        }
        if (contained.size < MIN_CHAPTER_LINKS) return null

        val ordered = orderChapters(contained)
        val meta = extractMetadata(doc, pageUrl)
        return NovelToc(
            title = meta.title,
            author = meta.author,
            coverUrl = meta.coverUrl,
            chapters = ordered.map { NovelChapterLink(it.text, it.url) },
            weakTitle = meta.weakTitle,
            weakAuthor = meta.weakAuthor,
            htmlLang = doc.selectFirst("html")?.attr("lang")?.trim()?.takeIf { it.isNotEmpty() },
            newestFirst = ordered !== contained,
            listKey = listKey(container),
            nextPage = nextPageUrl(doc, pageUrl),
        )
    }

    // ------------------------------------------------------------------ webnovel.com

    private val WEBNOVEL_BOOK_PATH = Regex("^(?:/[a-zA-Z]{2}(?:-[a-zA-Z]{2})?)?/book/([^/]+)(?:/([^/]+))?/?$")

    /** `…/book/<slug>_<id>/…` → `<id>` (the slug may be missing or differ between links). */
    private fun webnovelBookId(pageUrl: String): String? {
        val url = try { URL(pageUrl) } catch (e: Exception) { return null }
        val host = url.host.lowercase()
        if (host != "webnovel.com" && !host.endsWith(".webnovel.com")) return null
        return WEBNOVEL_BOOK_PATH.find(url.path)?.groupValues?.get(1)?.substringAfterLast('_')
    }

    /** Chapter addresses end in a long id: `<slug>_<id>` or the id alone. */
    private val WEBNOVEL_CHAPTER_ID = Regex("(?:^|_)\\d{8,}$")

    /** A page other than `/catalog` needs this many chapter links to count as the list. */
    private const val MIN_CHAPTERS_OUTSIDE_CATALOG = 30

    /**
     * Every chapter of every volume, in document order. The book page only links a few chapters,
     * which must never pass as the complete list.
     */
    private fun parseWebnovelCatalog(doc: Document, pageUrl: String, bookId: String): NovelToc? {
        val isCatalog = URL(pageUrl).path.trimEnd('/').endsWith("/catalog")
        // The mobile site and the browser view are built differently: without volume blocks take all links.
        val inVolumes = doc.select(".volume-item a[href]")
        val anchors = inVolumes.ifEmpty { doc.select("a[href]") }
        val found = LinkedHashMap<String, NovelChapterLink>()
        for (a in anchors) {
            val url = a.absUrl("href").substringBefore('#').substringBefore('?')
            if (url.isEmpty() || webnovelBookId(url) != bookId) continue
            val chapter = WEBNOVEL_BOOK_PATH.find(URL(url).path)?.groupValues?.get(2).orEmpty()
            if (chapter.isEmpty() || chapter == "catalog") continue
            if (inVolumes.isEmpty() && !WEBNOVEL_CHAPTER_ID.containsMatchIn(chapter)) continue
            // The link text also holds the row number and the age ("3 years ago").
            val title = a.attr("title").trim()
                .ifEmpty { a.selectFirst("strong")?.text()?.trim().orEmpty() }
                .ifEmpty { a.text().trim() }
            if (title.isEmpty()) continue
            // "Latest chapter" and "Read" links come first: the place in the list (the last one) counts.
            found.remove(url)
            found[url] = NovelChapterLink(title, url)
        }
        val chapters = found.values.toList()
        if (chapters.isEmpty() || (!isCatalog && chapters.size < MIN_CHAPTERS_OUTSIDE_CATALOG)) return null
        val meta = extractMetadata(doc, pageUrl)
        return NovelToc(
            title = meta.title,
            author = meta.author,
            coverUrl = meta.coverUrl,
            chapters = chapters,
            weakTitle = meta.weakTitle,
            weakAuthor = meta.weakAuthor,
            htmlLang = doc.selectFirst("html")?.attr("lang")?.trim()?.takeIf { it.isNotEmpty() },
        )
    }

    /** What the page looked like when no list was found, to be read off a screenshot. */
    fun webnovelDiagnosis(html: String, pageUrl: String): String? {
        if (webnovelBookId(pageUrl) == null) return null
        val doc = parse(html, pageUrl)
        val links = doc.select("a[href]").map { it.attr("href") }
        val books = links.filter { "/book/" in it }
        return "Diagnose: $pageUrl\nHTML ${html.length} · Links ${links.size} · Buchlinks ${books.size} · " +
            "Bandblöcke ${doc.select(".volume-item").size}\n" + books.takeLast(3).joinToString("\n")
    }

    // ------------------------------------------------------------------ split lists

    private fun folderOf(path: String): String = path.trimEnd('/').substringBeforeLast('/', "")

    private fun listKey(el: Element): String = "${el.tagName()}|${el.className()}|${el.id()}"

    private val LATEST_HEADING = Regex("latest|newest|recent|最新|neueste", RegexOption.IGNORE_CASE)

    /**
     * [container] plus equally built blocks next to it or next to its parents (one list per volume).
     * Without this a single large volume wins and the other volumes are lost.
     */
    private fun withSiblingLists(container: Element, candidates: List<LinkEntry>): List<Element> {
        val roots = arrayListOf(container)
        val known = candidates.filter { isInside(it.el, container) }.mapTo(HashSet()) { it.url }
        var node = container
        while (true) {
            val parent = node.parent() ?: break
            if (node.className().isNotEmpty()) {
                for (sibling in node.siblingElements()) {
                    if (sibling.tagName() != node.tagName() || sibling.className() != node.className()) continue
                    if (LATEST_HEADING.containsMatchIn(sibling.text().take(60))) continue
                    if (candidates.any { it.url !in known && isInside(it.el, sibling) }) roots.add(sibling)
                }
            }
            node = parent
        }
        return roots
    }

    private val NEXT_PAGE_TEXT = Regex(
        "^(下一页|下一頁|下页|下頁|next( page)?|nächste( seite)?)\\s*[›»>→]*$|^[›>]$",
        RegexOption.IGNORE_CASE,
    )

    private fun nextPageUrl(doc: Document, pageUrl: String): String? {
        val self = pageUrl.substringBefore('#')
        val host = try { URL(pageUrl).host } catch (e: Exception) { return null }
        val found = ArrayList<String>()
        doc.select("link[rel=next], a[rel=next], li.next a[href]").forEach { found.add(it.absUrl("href")) }
        doc.select("a[href]").filter { NEXT_PAGE_TEXT.matches(it.text().trim()) }.forEach { found.add(it.absUrl("href")) }
        // Many Chinese sites offer the pages as a drop-down.
        for (select in doc.select("select")) {
            val options = select.select("option[value]").filter { it.attr("value").contains('/') }
            if (options.size < 2) continue
            val current = options.indexOfFirst { it.absUrl("value") == self || it.hasAttr("selected") }.coerceAtLeast(0)
            options.getOrNull(current + 1)?.let { found.add(it.absUrl("value")) }
        }
        return found.map { it.substringBefore('#') }.firstOrNull { next ->
            next != self && try { URL(next).host == host } catch (e: Exception) { false }
        }
    }

    /**
     * A further page of a split list. No minimum number of links: the last page is often short.
     * Only addresses built like the already known chapters count.
     */
    fun parseMorePage(html: String, pageUrl: String, toc: NovelToc): NovelTocPage {
        val doc = parse(html, pageUrl)
        val knownUrls = toc.chapters.mapNotNull { try { URL(it.url) } catch (e: Exception) { null } }
        val templates = knownUrls.mapTo(HashSet()) { hrefTemplate(it) }
        val folders = knownUrls.mapTo(HashSet()) { folderOf(it.path) }.apply { remove("") }
        val roots = doc.body().allElements.filter { listKey(it) == toc.listKey }
        val links = collectLinks(doc, pageUrl)
            .filter { entry -> roots.any { isInside(entry.el, it) } }
            .filter { it.template in templates || folderOf(it.path) in folders }
            .distinctBy { it.url }
        val ordered = if (toc.newestFirst) links.asReversed() else links
        return NovelTocPage(ordered.map { NovelChapterLink(it.text, it.url) }, nextPageUrl(doc, pageUrl))
    }
}
