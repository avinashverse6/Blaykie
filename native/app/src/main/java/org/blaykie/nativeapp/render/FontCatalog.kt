package org.blaykie.nativeapp.render

// Regular faces from a fixed Google Fonts revision. Listing them never needs a network request.
private const val FONT_ROOT =
    "https://raw.githubusercontent.com/google/fonts/99c71a05dd6b9e1224bd42d3ecef52ad91f72f65/ofl/"

internal data class DownloadableFont(val name: String, val path: String, val bytes: Int, val sha256: String) {
    val url get() = FONT_ROOT + path
    val face get() = FontFace(name, 400, false)
}

internal val fontCatalog = mapOf(
    "Serif" to listOf(
        DownloadableFont("Caladea", "caladea/Caladea-Regular.ttf", 81600,
            "f1e899278b7b4491aba5b6a8253c4b04c050cc59b21865be5c37559a775153cd"),
        DownloadableFont("Crimson Text", "crimsontext/CrimsonText-Regular.ttf", 107200,
            "48e6c5d5ad1d01599d374ecb817e15890d1feb3b8a3a88e527d44c90389e1f06"),
        DownloadableFont("EB Garamond", "ebgaramond/EBGaramond%5Bwght%5D.ttf", 851176,
            "ef9512f92f6d579e5dc75af59a5a4b1b8b47d2eda89e00b954d44520e5369027"),
        DownloadableFont("Gelasio", "gelasio/Gelasio%5Bwght%5D.ttf", 168556,
            "4daecea457258c9ebeb8bc99ed3fd24353618bfad3ea4b93fa0b5d0468fc04e4"),
        DownloadableFont("Libre Baskerville", "librebaskerville/LibreBaskerville%5Bwght%5D.ttf", 171900,
            "05a95421961341c5b2556285e8415df9db27dab4f4abe22b446b3c6a8b916c5d"),
        DownloadableFont("Noto Serif", "notoserif/NotoSerif%5Bwdth,wght%5D.ttf", 1887192,
            "4d8e6761424656867019081a1a01336f3cb086982682698714054fc33f782713"),
        DownloadableFont("Source Serif 4", "sourceserif4/SourceSerif4%5Bopsz,wght%5D.ttf", 1209508,
            "97b2d4da6e3cb494b5a1e66ae176914d852ccabef49e0c02c0df25f3e39aca0b"),
    ),
    "Sans serif" to listOf(
        DownloadableFont("Arimo", "arimo/Arimo%5Bwght%5D.ttf", 496268,
            "e43898b143ec826ac8cb4034816458a7047fbe0836558de2a1f8c6223ae3e0ca"),
        DownloadableFont("Carlito", "carlito/Carlito-Regular.ttf", 628032,
            "f6418f708baede9789daef5d458c0f53d2a888af9820e8062934e504fedc6595"),
        DownloadableFont("Inter", "inter/Inter%5Bopsz,wght%5D.ttf", 876576,
            "29160a80ff49ddcab2c97711247e08b1fab27a484a329ce8b813d820dc559031"),
        DownloadableFont("Open Sans", "opensans/OpenSans%5Bwdth,wght%5D.ttf", 532636,
            "36643644f318a812aab2d2ed3bb98f8cf0872527f835fe9398d95fe6b9adb878"),
        DownloadableFont("Roboto", "roboto/Roboto%5Bwdth,wght%5D.ttf", 488584,
            "d7598e12c5dbef095ff8272cfc55da0250bd07fbdecbac8a530b9b277872a134"),
    ),
    "Monospace" to listOf(
        DownloadableFont("Cousine", "cousine/Cousine-Regular.ttf", 296856,
            "1da22250675fc4c42fcf3a9736c44bc0570516105331443b663fd5cfbd1412fe"),
        DownloadableFont("Inconsolata", "inconsolata/Inconsolata%5Bwdth,wght%5D.ttf", 347180,
            "23ded25b447074d00659392bf9b1123d89df55cb07b0ad9bfef3366d199b5fcb"),
    ),
    "Devanagari" to listOf(
        DownloadableFont("Hind", "hind/Hind-Regular.ttf", 299532,
            "01de158022f53077b52303e46de3b0ab5fb245222a7ffe25a2a57fdd9e969162"),
        DownloadableFont("Mukta", "mukta/Mukta-Regular.ttf", 432248,
            "2958e4af564507df2a856164df6f9978dacb03f999a4f34a0c269dc8a4de9688"),
        DownloadableFont("Noto Sans Devanagari", "notosansdevanagari/NotoSansDevanagari%5Bwdth,wght%5D.ttf", 641944,
            "14ec4af41f27482216d1c2229f417ff9b1425e1babb014e57d1d40d03229853e"),
        DownloadableFont("Noto Serif Devanagari", "notoserifdevanagari/NotoSerifDevanagari%5Bwdth,wght%5D.ttf", 757692,
            "1191e07bfeb062d80e252eb85b0eafdfbda1e350707a2a60628668e8f677dbbb"),
        DownloadableFont("Tiro Devanagari Hindi", "tirodevanagarihindi/TiroDevanagariHindi-Regular.ttf", 423224,
            "d2abcb4d352f0bfab91632df5d9c8173882073c182e662fa731a5a738e6681d7"),
    ),
    "Gujarati" to listOf(
        DownloadableFont("Hind Vadodara", "hindvadodara/HindVadodara-Regular.ttf", 243376,
            "064d35104e20e5508f2ed40d0634e30fb5f990aa011d884e0b4541c0fb9d881d"),
        DownloadableFont("Mukta Vaani", "muktavaani/MuktaVaani-Regular.ttf", 459720,
            "296f0086902c79f422d9c4a9a03b6e42433a5e7b5e213e7e00f2d1c8fd4f266c"),
        DownloadableFont("Noto Sans Gujarati", "notosansgujarati/NotoSansGujarati%5Bwdth,wght%5D.ttf", 672904,
            "9901d8552f1dd5d2c50dbd4caa6f6e174e74e8264f06594ab259ae6e7b1ac428"),
        DownloadableFont("Noto Serif Gujarati", "notoserifgujarati/NotoSerifGujarati%5Bwght%5D.ttf", 378356,
            "b76ad2086be5faa06a2e0d89e2ff58691d3754d1bb20f9dff0d7b10516c18831"),
        DownloadableFont("Rasa", "rasa/Rasa%5Bwght%5D.ttf", 474404,
            "10d2f75aaf7b3f232c948c34584c49caf0cdd17a4c93eb7a5aeb3438efd42e19"),
    ),
)
