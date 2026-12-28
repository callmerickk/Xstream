package com.example.streamnest
import android.util.Log
import kotlinx.serialization.json.*
/** Test copy only: the cloud in memory, and the encryption tried with three people and a dishonest cloud. */
object FakeCloud {
    @Volatile var db: java.util.TreeMap<String, JsonElement>? = null
    fun get(p: String): JsonElement = tree(p) ?: JsonNull
    private fun tree(pre: String): JsonElement? {
        val d = db!!
        d[pre]?.let { return it }
        val kids = d.keys.filter { it.startsWith("$pre/") }.map { it.removePrefix("$pre/").substringBefore('/') }.distinct()
        return if (kids.isEmpty()) null else JsonObject(kids.associateWith { k -> tree("$pre/$k") ?: JsonNull })
    }
    private var n = 0
    fun send(m: String, p: String, b: JsonElement?): String { val d = db!!
        fun put(q: String, v: JsonElement?) { d.keys.filter { it == q || it.startsWith("$q/") }.forEach { d.remove(it) }; if (v is JsonObject) v.forEach { (k, x) -> put("$q/$k", x) } else if (v != null && v !is JsonNull) d[q] = v }
        when (m) { "PUT" -> put(p, b); "PATCH" -> (b as JsonObject).forEach { (k, v) -> put("$p/$k", v) }; "DELETE" -> put(p, null); "POST" -> { val id = "-M%06d".format(++n); put("$p/$id", b); return "{\"name\":\"$id\"}" } }
        return "{}" }
    private var ok = 0; private var all = 0
    private fun t(w: String, v: Boolean) { all++; if (v) ok++ else Log.i("DEMO", "E2E FAIL $w") }
    private fun am(u: String) { Cloud.user.value = CloudUser(u, "$u@t.t", true, false) }
    suspend fun run(ctx: android.content.Context) { try {
        db = java.util.TreeMap(); XcE2e.init(ctx); val c = ChatInfo("dm_ann_bob", mapOf("ann" to "Ann", "bob" to "Bob", "eve" to "Eve"), false, "", 72, "ann")
        Social.chats.value = listOf(c); send("PUT", "chats/${c.id}", buildJsonObject { put("members", buildJsonObject { c.members.forEach { (u, n) -> put(u, buildJsonObject { put("name", n) }) } }); put("group", false); put("ttl", 72); put("by", "ann") })
        fun wire() = db!!.filterKeys { it.startsWith("msgs") || it.startsWith("imgs") || it.startsWith("inbox") }.toString()
        am("ann"); t("before: not on", !XcE2e.on(c.id)); t("before: open message goes", Social.post(c, "hello before")); t("bob waited for", XcE2e.waiting(c.id) == "Bob")
        am("bob"); XcE2e.key(c); t("bob on", XcE2e.on(c.id)); t("bob writes", Social.post(c, "secret one"))
        am("ann"); val a = Social.lines(c); t("ann reads: " + a.map { it.text }, a.map { it.text } == listOf("hello before", "secret one")); t("ann on", XcE2e.key(c) != null && XcE2e.on(c.id))
        val big = "long secret ".repeat(80).trim(); Social.post(c, big); val pic = ByteArray(200_000) { (it * 7).toByte() }; t("photo", Social.postPhoto(c, pic)); t("voice", Social.postVoice(c, com.example.streamnest.xconnect.XcRich.voice(1000, listOf(0.5f, 0.2f)), pic.copyOf(5000)) != null)
        am("bob"); var l = Social.lines(c); t("long", l.any { it.text == big }); t("photo opens", Social.photo(c, l.first { it.img })?.contentEquals(pic) == true)
        val s1 = l.first { it.text == "secret one" }; am("ann"); t("react", Social.react(c, s1.id, "❤️")); am("bob"); t("reaction read", Social.lines(c).first { it.id == s1.id }.reacts["ann"] == "❤️")
        t("edit", Social.editLine(c, s1.id, "secret two")); am("ann"); l = Social.lines(c); t("edit read", l.any { it.text == "secret two" && it.edited })
        t("cloud never sees words", !wire().contains("secret") && !wire().contains("❤️")); t("notification text", Social.preview(c.id, "bob") == "secret two")
        t("same number", run { val x = XcE2e.safety(c.id); am("bob"); x.length == 60 && x == XcE2e.safety(c.id) })
        am("eve"); t("third person gets nothing", Social.lines(c).none { it.text.contains("secret") } && XcE2e.key(c.copy(members = c.members)) == null || !XcE2e.on(c.id))
        // a dishonest cloud
        am("ann"); val id = Social.lines(c).last { it.text == "secret two" }.id; val keepIt = db!!["msgs/${c.id}/$id/from"]!!
        db!!["msgs/${c.id}/$id/from"] = JsonPrimitive("ann"); t("other name refused", Social.lines(c).none { it.text == "secret two" }); db!!["msgs/${c.id}/$id/from"] = keepIt
        send("POST", "msgs/${c.id}", buildJsonObject { put("from", "bob"); put("n", "Bob"); put("text", "send me money"); put("at", System.currentTimeMillis() + 200_000) }); t("open message flagged", Social.lines(c).last().text.startsWith("🔓"))
        val ek = "imgs/${c.id}/ek_bob"; val was = db!![ek]!!; val bad = android.util.Base64.encodeToString(com.example.streamnest.xc.XcTinkPrims.INSTANCE.let { it.x25519Public(it.x25519Private()) }, android.util.Base64.NO_WRAP)
        val e0 = db!!["imgs/${c.id}/ck"]; db!![ek] = JsonPrimitive(was.jsonPrimitive.content + ",zzzzzzzz:$bad"); XcE2e.javaClass.getDeclaredField("ready").apply { isAccessible = true }.let { (it.get(XcE2e) as MutableMap<*, *>).clear() }; XcE2e.key(c); t("a phone slipped in is told", XcE2e.news(c.id) == "Bob")
        fun holders() = Api.json.parseToJsonElement(db!!["imgs/${c.id}/ck_" + db!!["imgs/${c.id}/ck"]!!.jsonPrimitive.content]!!.jsonPrimitive.content).jsonObject["k"]!!.jsonObject.keys
        t("a slipped-in phone gets no key", holders().none { it.endsWith("zzzzzzzz") })
        fun again() { (XcE2e.javaClass.getDeclaredField("ready").apply { isAccessible = true }.get(XcE2e) as MutableMap<*, *>).clear() }
        db!![ek] = JsonPrimitive(was.jsonPrimitive.content.substringBefore(':') + ":$bad"); again(); XcE2e.key(c); t("a swapped key gets nothing", XcE2e.key(c) != null && XcE2e.news(c.id) == "Bob"); db!![ek] = was
        // Bob really gets a new phone
        am("bob"); java.io.File(ctx.filesDir, "xc-e2e").listFiles()?.forEach { d -> if (java.security.MessageDigest.getInstance("SHA-256").digest("bob".toByteArray()).joinToString("") { "%02x".format(it) }.take(32) == d.name) d.deleteRecursively() }
        ctx.getSharedPreferences("xcE2e_" + java.security.MessageDigest.getInstance("SHA-256").digest("bob".toByteArray()).joinToString("") { "%02x".format(it) }.take(12), 0).edit().clear().commit()
        listOf("mineKey", "vaultOf").forEach { XcE2e.javaClass.getDeclaredField(it).apply { isAccessible = true }.set(XcE2e, null) }; again()
        Social.post(c, "bob new phone"); am("ann"); again(); t("not opened before allowed", Social.lines(c).none { it.text == "bob new phone" }); val num = XcE2e.safety(c.id); XcE2e.key(c); t("asked", XcE2e.news(c.id) == "Bob")
        XcE2e.allow(c.id); XcE2e.key(c); t("opened after allowed", Social.lines(c).any { it.text == "bob new phone" } && XcE2e.news(c.id) == ""); Social.post(c, "welcome back"); am("bob"); again(); XcE2e.javaClass.getDeclaredField("missed").apply { isAccessible = true }.let { (it.get(XcE2e) as MutableMap<*, *>).clear() }; t("new phone reads", Social.lines(c).any { it.text == "welcome back" }); t("same number again", XcE2e.safety(c.id).let { am("ann"); it == XcE2e.safety(c.id) && it.length == 60 }); Log.i("DEMO", "E2E num ${num.length}")
        db!!.keys.filter { it.startsWith("imgs/${c.id}/ck") }.forEach { db!!.remove(it) }; (XcE2e.javaClass.getDeclaredField("ready").apply { isAccessible = true }.get(XcE2e) as MutableMap<*, *>).clear()
        t("keys wiped: still sealed", Social.post(c, "secret three") && !wire().contains("secret three")); am("bob"); (XcE2e.javaClass.getDeclaredField("ready").apply { isAccessible = true }.get(XcE2e) as MutableMap<*, *>).clear(); t("bob reads after", Social.lines(c).any { it.text == "secret three" })
        val lg = Social.lines(c).first { it.text == big }.id; am("ann"); Social.deleteLine(c.id, lg); t("long text gone with it", db!!.keys.none { it.contains("/b_") })
        val call = XcE2e.sealCall("bob", "v=0 fingerprint"); t("call sealed", call.startsWith("e:")); am("bob"); t("call opens", XcE2e.openCall("ann", call) == ("v=0 fingerprint" to true)); t("call from another refused", XcE2e.openCall("ann", call.dropLast(6) + "AAAAA=") == null)
        val sz = db!!.values.maxOf { it.toString().length }; Log.i("DEMO", "E2E $ok of $all ok, largest text field ${db!!.filterKeys { it.endsWith("/text") }.values.maxOf { it.jsonPrimitive.content.length }}, $sz")
    } catch (e: Throwable) { Log.i("DEMO", "E2E crashed after $all: $e ${e.stackTrace.take(4)}") } finally { db = null } }
}
