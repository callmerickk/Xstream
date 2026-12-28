package com.example.streamnest

/** Phone control: which apps handle money (bank, payment, wallet, trading). They are covered while a friend controls the
 *  phone. Plain rules by package and app name, checked without a phone. When in doubt it is covered. */
object XcMoney {
    private val exact = setOf(
        "com.google.android.apps.walletnfcrel", "com.google.android.apps.nbu.paisa.user", "net.one97.paytm", "com.phonepe.app", "in.org.npci.upiapp",
        "com.dreamplug.androidapp", "com.mobikwik_new", "com.freecharge.android", "com.samsung.android.spay", "com.samsung.android.spaylite", "in.amazon.mshop.android.payments",
        "com.csam.icici.bank.imobile", "com.sbi.lotusintouch", "com.sbi.sbiyono", "com.snapwork.hdfc", "com.axis.mobile", "com.msf.kbank.mobile", "com.zerodha.kite3", "com.nextbillion.groww",
        "com.squareup.cash", "com.venmo", "com.revolut.revolut", "co.uk.getmondo", "com.starlingbank.android", "de.number26.android", "com.transferwise.android", "com.binance.dev", "com.coinbase.android", "io.metamask", "com.wallet.crypto.trustapp",
    )
    private val part = listOf("bank", "paytm", "phonepe", "wallet", "paisa", "paypal", "bhim", "mobikwik", "netbanking", "upstox", "zerodha", "groww", "binance", "coinbase", "metamask", "crypto", "creditcard", "razorpay", "payzapp", "coinswitch", "coindcx")
    private val word = setOf("upi", "pay", "payments", "payment", "yono", "imobile", "sbi", "hdfc", "icici", "kotak", "money", "trading", "broker", "demat", "loan", "loans", "forex", "venmo", "revolut", "monzo", "wise")
    private val name = Regex("""\b(bank(ing)?|pay|upi|wallet|bhim|yono|money|trading|trade|demat|loans?|credit card|paypal|paytm|phonepe|gpay)\b""", RegexOption.IGNORE_CASE)

    fun covers(pkg: String, label: String = ""): Boolean {
        val p = pkg.lowercase(); if (p.isEmpty()) return false
        if (p in exact) return true
        if (part.any { it in p.replace("_", "") }) return true
        if (p.split('.', '_', '-').any { it in word }) return true
        return name.containsMatchIn(label)
    }
}

/** Where a touch on the shared picture is on the phone's own screen: the picture keeps the shape it had when sharing began, so
 *  a turned phone sits in the middle of it with empty edges. null = on an empty edge. */
object XcAim {
    fun at(x: Float, y: Float, picW: Int, picH: Int, w: Int, h: Int): Pair<Float, Float>? {
        if (picW <= 0 || picH <= 0 || w <= 0 || h <= 0 || x.isNaN() || y.isNaN()) return null
        val k = minOf(picW.toFloat() / w, picH.toFloat() / h)
        val px = (x * picW - (picW - w * k) / 2f) / k; val py = (y * picH - (picH - h * k) / 2f) / k
        val edge = 0.02f
        if (px < -w * edge || px > w * (1 + edge) || py < -h * edge || py > h * (1 + edge)) return null
        return px.coerceIn(0f, w - 1f) to py.coerceIn(0f, h - 1f)
    }
}
