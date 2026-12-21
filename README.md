<div align="center">

# Blaykie Citation Manager

**Add Zotero-style citations and a formatted bibliography to your Word file, right on your phone.**

Desktop-style citing on Android. APA 7 built in, plus your own citation styles.

[![Release](https://img.shields.io/github/v/release/avinashverse6/Blaykie?label=release&color=2f5bea)](https://github.com/avinashverse6/Blaykie/releases)
[![License](https://img.shields.io/badge/license-AGPL--3.0--or--later-orange)](LICENSE)
[![Downloads](https://img.shields.io/github/downloads/avinashverse6/Blaykie/total?color=brightgreen)](https://github.com/avinashverse6/Blaykie/releases)
[![Android](https://img.shields.io/badge/Android-7.0%2B-3ddc84)](#install)
[![Citations](https://img.shields.io/badge/APA%207%20%C2%B7%20Zotero%20%C2%B7%20CSL-1d2230)](#works-beyond-apa)

[Download](https://github.com/avinashverse6/Blaykie/releases) · [What it does](#what-it-does) · [How to use it](#how-to-use-it) · [Beyond APA](#works-beyond-apa) · [Privacy](#privacy-and-safety) · [Compare](#how-is-this-different)

</div>

> **Not affiliated.** Blaykie is an independent project. It is not affiliated with, endorsed by, or connected to Zotero or Microsoft. "Zotero" and "Microsoft Word" are trademarks of their respective owners and are used here only to say what Blaykie works with.

<p align="center">
  <img src="docs/images/01-home.jpg" width="230" alt="Blaykie home screen">
  &nbsp;
  <img src="docs/images/03-mobile-view.jpg" width="230" alt="Citation highlighted in the document view">
  &nbsp;
  <img src="docs/images/05-insert-citation.jpg" width="230" alt="Insert citation screen">
</p>

## What it does

You write your essay, thesis chapter or paper in a normal Word (`.docx`) file. Blaykie lets you open that file on your phone, tap the place where a citation belongs, pick the source from **your own Zotero library**, and the citation is written into your text. At the end of the document, a **bibliography** is built for you, with hanging indent and italics where the style asks for them.

Then you export. Blaykie saves a **new copy** of your document. **Your original file is never changed.**

It is made for people who write on the move: students, researchers, and teachers in the humanities and social sciences who want proper citations without waiting to get back to a laptop.

## Why it exists

On a laptop, the Zotero plugin in Word puts a citation into your document with one click. On a phone, that has been missing: Word mobile does not have the usual citation tools, and Zotero's Android app is for managing your library and reading PDFs, not for placing citations inside your document. Blaykie fills that gap.

## How to use it

1. **Open your document.** Tap *Open a Word document* and pick your `.docx`.
2. **Tap where the citation goes.** Tap a paragraph in the document view. It works in both views: *Mobile* (text fits your screen) and *Print* (looks like a real page).
3. **Search and pick.** Search your Zotero library and choose one or more sources.
4. **Add details if needed.** Page number, chapter, a prefix like "see", a suffix, or hide the author, and check the live preview.
5. **Insert.** The citation appears highlighted in your text, and the bibliography at the end updates by itself.
6. **Export.** Blaykie saves a new `.docx` with everything in place. Open it in Word or Google Docs.

You can keep several documents in the app (for example, a paper and a proposal) and go back to any of them exactly where you stopped.

<p align="center">
  <img src="docs/images/02-documents.jpg" width="230" alt="Your documents list">
  &nbsp;
  <img src="docs/images/04-print-layout.jpg" width="230" alt="Print layout view">
  &nbsp;
  <img src="docs/images/06-bibliography.jpg" width="230" alt="Bibliography with hanging indent and italics">
</p>

> The citations and references in these screenshots are sample data used only to show how the app looks. They do not represent the views or claims of the cited authors.

## Features

- **Cite in place.** Tap a paragraph, insert a citation, see it highlighted. Remove it or undo it any time.
- **Bibliography that builds itself.** Added at the end of your document and updated after every change, with hanging indent and italics.
- **Citation options.** Page, chapter, paragraph or section; prefix and suffix; "Author (2020)" or "(Author, 2020)"; omit the author; edit a citation later.
- **Two views.** *Mobile view* for comfortable reading, *Print layout* to see your pages.
- **Many documents, no losing your place.** Rename, delete, and resume each document with its citations and settings.
- **Your Zotero library.** Search and pick from your own library. Blaykie stores your key encrypted on the phone.
- **Hindi and Gujarati text** displays correctly.
- **Original file stays safe.** Blaykie always exports a new file.

## Editing a Word document

- Choose **New document** for a blank A4 file, or open an existing DOCX. Blaykie saves edits privately. Use Export to write a separate Word file.
- In Mobile view, tap a paragraph. Use the quick formatting buttons or the up arrow to expand **Home**. Select text first to format a range. With no selection, text formatting applies to the paragraph. Alignment and spacing affect the entire paragraph.
- Press Enter or paste several lines to make separate paragraphs. **Join with previous paragraph** keeps the first paragraph's layout. Some edits involving protected fields, citations, complex objects or section breaks are restricted.
- **Find and replace** searches body paragraphs without matching case. Review each match before replacing or deleting it.
- Choose **Home → Styles** for Normal or Heading 1–3. **Bullets and numbering** creates single-level Word lists. Enter continues a list. Enter on an empty list item returns to body text.
- **Redo** appears beside Undo. A new edit or opening another document clears the redo history. Saved edits survive closing the app. Redo history stays in memory only.
- **Insert → Table** adds a grid below the current paragraph. To update it, tap the paragraph just above it and choose **Insert → Edit table below**. The grid supports up to 20 rows and 6 columns with 500 characters per cell. Empty the last row or column before removing it. Imported tables with custom formatting or merged cells remain read-only.
- **Insert → Picture** adds a still JPEG, PNG or WebP image below the paragraph. Choose a file up to 16 MiB. Large pictures are downsampled for mobile use.
- In **Layout**, choose A4 or Letter, orientation and margins. You can add a one-line header, footer and page numbers. Use the page icon to check Print view. Multi-section layouts and existing header or footer parts are protected from replacement.
- After a Word export, choose **Print / Save as PDF** and select **Save as PDF** in Android's print dialog if available. Check the preview before saving. Complex layouts can differ from Word. Nested tables and oversized table rows can prevent PDF output.
- Choose **Home → Font → Download fonts** to browse 24 optional families offline, including Devanagari and Gujarati. Tap a family to download its regular face, then tap **Done** and select it in **Font**. The file is verified against its expected size, SHA-256 and font metadata. It works offline until removed. Use **Remove** in the font list to free space. Downloading does not apply a font to existing text.
- Choose **Home → Font → Add font** to import a single-face TTF or OTF file you are allowed to use. Add regular, bold and italic faces separately. The limit is 16 MiB per file and 64 MiB or 48 faces in total. Fonts stay in private device storage and are excluded from Android backup.
- DOCX export records the family name. The font file is never embedded by this importer. Other devices may substitute a font if it is missing. Blaykie uses Tinos when Times New Roman is unavailable.

## Works beyond APA

APA 7 is built in and works out of the box. If your field uses something else, you can bring your own style.

- Blaykie supports **Citation Style Language (CSL)** styles. Import a `.csl` file for your department, journal or university, for example an **ASA**, **Harvard** or **Chicago author-date** style, and Blaykie uses it for your citations and bibliography.
- This is **experimental**. The checked-in release includes the runtime with the setting off by default. Debug builds default it on. Builds made with `-PcslInRelease=false` omit the runtime. Turn on *Custom citation styles (experimental)* in Settings, then import your style under *Settings → Citations*.
- Use independent **author-date** styles. Numbered and footnote styles are not supported yet.
- CSL builds include ASA, Chicago author-date and Cite Them Right Harvard. You can also import styles. Get them from the [CSL style repository](https://www.zotero.org/styles).
- Known limit: for Hindi and Gujarati author names, a custom style may join the surname and the given name without a comma. The built-in APA handles them correctly.

## How is this different?

Blaykie focuses on **placing citations into your Word file on a phone**. It also supports common personal-library tasks.

| | **Blaykie** | **Zotero for Android** | **Word mobile app** |
|---|---|---|---|
| Insert a citation from your Zotero library into your Word file on the phone | Yes | Not listed among its features | Not available, as far as we know |
| Bibliography built and updated automatically | Yes | Not listed among its features | Not available, as far as we know |
| Hanging indent and italics in the bibliography | Yes | Not listed among its features | Manual formatting |
| Organise collections and edit personal references | Yes | Yes | No |
| Read and annotate PDFs | No | Yes | No |
| Full word processing (tables, review tools, and more) | No | No | Yes |

*Comparison based on public documentation as of November 2026. Apps change, so please check each app's current features. Zotero's documentation describes inserting items into a word processor as something done from the Zotero desktop app, with the word-processor plugin.*

Blaykie works best **together** with the apps above: keep your library in Zotero, write in Word, and use Blaykie to put the citations in when you are on your phone.

## Library tools

These features are in testing on the library-tools branch. In **Library**, open the three-dot menu. The available actions depend on the current library, selected item and account permissions. Group libraries remain read-only.

- **Add by identifier** under **+** accepts DOI, ISBN, PMID, arXiv IDs and supported links. Scan a book's EAN-13 barcode with the system camera or type the number. Check publisher data, author names and item type before saving. Some services return a single display name per author.
- **Share to Blaykie** from a browser accepts plain text containing a link or identifier. For webpages, check the title and URL and remove any private query parameters before saving. It does not scrape pages or capture PDFs.
- **Edit reference** lets you change existing fields and creator names. If another device has changed the record, refresh and review the newer version before retrying. Changes do not rewrite existing document sessions.
- **Manage collections** creates, renames and deletes collections and subcollections. Use **Change collections** on an item to add or remove its membership. Deleting a collection removes its subcollections across devices and leaves the items in My Library.
- **Reference notes** displays up to 100 child notes as text. Adding a plain-text note requires notes and write access. Existing rich notes cannot be edited here.
- **Offline references** downloads an encrypted copy of personal reference metadata, up to 10,000 records or 12 MiB, with a 4 MiB limit per network page. This excludes attachments, notes, tags, collections and abstracts. Refresh manually after changes. Use **Search offline references** in the citation picker for up to 200 matches. Other actions such as refreshing references during export can still require a connection.
- **Create bibliography** works with loaded or downloaded items. Select up to 500 to copy a plain-text list in built-in APA 7, independently of your document's style.

## Privacy and safety

- Blaykie re-encodes inserted pictures locally. Private working copies can remain in the document folder after Undo until that document is deleted. Export embeds the inserted picture data in the new DOCX.
- Printing passes the rendered pages to the Android print system. Choose a trusted print service or save locally as PDF.

- Blaykie includes no analytics. Your personal Zotero key is encrypted using Android Keystore and sent to `api.zotero.org` to authenticate requests. Searching sends search terms. Adding or editing items sends the metadata you submit and needs write permission. Read-only keys work for reading.
- Key setup opens Zotero in your browser. Builds configured for OAuth also use `www.zotero.org` for authorization and token exchange. Treat the app's OAuth client credentials as public because APKs contain them. Never use personal API keys as build credentials.
- **Fetch details** sends the identifier to `api.crossref.org` (DOI), `openlibrary.org` (ISBN), `www.ebi.ac.uk` (Europe PMC for PMID) or `export.arxiv.org` (arXiv). The system camera receives a temporary photo destination. Blaykie decodes the photo locally and attempts to delete it after scanning.
- Saving references, collection changes and notes sends the submitted data to Zotero. Notes access is requested separately from initial sign-in. Shared links require review. Remove offline metadata under **Offline references**. Removing the account clears its offline download.
- Tapping a download in the font catalog requests that file from `raw.githubusercontent.com` (Google Fonts on GitHub). GitHub receives the font path and normal connection data, including your IP address. Blaykie sends no document text or Zotero credentials. Browsing, opening a document and using an installed font do not trigger font downloads.
- Manual and enabled automatic update checks request the latest release from `api.github.com`. Following release links opens GitHub. Services receive normal connection information such as your IP address.
- Imported DOCX files and session journals are stored locally. Export to a **new** destination. Exported files can include citation metadata and existing document content. A cloud storage provider you choose may sync files.


## Install

1. Open the [**Releases**](https://github.com/avinashverse6/Blaykie/releases) page and download the latest `.apk` file.
2. Open the file on your Android phone (Android 7.0 or newer). If Android asks, allow installation from your browser or file manager.
3. To update later, download the newer `.apk` and install it over the old one.

There is one APK for all phones. Each release also has a `.apk.sha256` file so you can check that your download is untouched.

<details>
<summary>Check your download (optional)</summary>

Compare the SHA-256 of the downloaded `.apk` with the value in the `.apk.sha256` file. Official releases are signed with a certificate whose SHA-256 fingerprint is:

`7E:D9:EA:9F:95:80:B9:14:70:AB:53:CB:D7:C6:65:19:80:32:3C:92:3C:71:FD:F7:E7:39:26:71:B1:4F:3F:9A`

A debug build is a separate app with a different signature and does not share data with the release app.

</details>

## Get your Zotero key

1. Sign in at [zotero.org](https://www.zotero.org) and open **Settings → Security** (or [zotero.org/settings/keys](https://www.zotero.org/settings/keys)).
2. Create a new private key with **read** access to your personal library.
3. In Blaykie, paste the key on the first screen (or later under *Settings → Account*).

## What it can't do yet

- Editing works one paragraph at a time. Cross-paragraph selection and table editing are unavailable.
- Tables and protected parts of a document cannot be edited. Check the formatting after export.
- In *Print layout*, page breaks are close to Word's but not exact.
- Older citations that were not made in Blaykie can be removed but not edited.
- Numbered and footnote citation styles are not supported yet.


## For developers

Blaykie is a native Android app (Kotlin and Jetpack Compose) in the [`native/`](native) folder. Builds and releases run on GitHub Actions. Custom CSL styles run through [citeproc-js](https://github.com/Juris-M/citeproc-js) in a hidden WebView. See [`docs/`](docs) for notes, [`THIRD_PARTY_NOTICES.md`](THIRD_PARTY_NOTICES.md) for credits, and the issue tracker for bugs and ideas. The repository root also contains an older prototype that is no longer maintained.

## Contributing

Bug reports and suggestions are welcome. Please [open an issue](https://github.com/avinashverse6/Blaykie/issues).

## License

Copyright (C) 2026 Avinash

Licensed under **AGPL-3.0-or-later**. See [LICENSE](LICENSE) and [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md).

Versions released before this license change were MIT-licensed and remain MIT-licensed for those versions. The last commit on `main` carrying the MIT license was `2971cc3c3bcb86b497cf19e5d5c32263a1c02b6d` (2026-11-07 07:08:43 +05:30).

For other license requests, please use this repository's GitHub page.

---

Made by Avinash. Blaykie is not affiliated with Zotero.
