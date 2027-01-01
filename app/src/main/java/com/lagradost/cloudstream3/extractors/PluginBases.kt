package com.lagradost.cloudstream3.extractors

// Names that CineStream and StreamPlay register or build on. Our own readers under those names: the same packed-player
// reading and Dood / StreamSB reading as the rest of this folder.

open class DoodLaExtractor : DoodStream()
open class DoodYtExtractor : DoodLaExtractor() { override val mainUrl = "https://dood.yt" }
open class StreamSB8 : StreamSB() { override val mainUrl = "https://streamsb.com" }

open class FilemoonV2 : PackedPlayerExtractor() { override val name: String = "Filemoon"; override val mainUrl: String = "https://filemoon.to" }
open class VidHidePro6 : VidHidePro() { override val mainUrl: String = "https://vidhidepre.com" }
open class VidhideExtractor : PackedPlayerExtractor() { override val name: String = "VidHide"; override val mainUrl: String = "https://vidhide.com" }
open class Vidmolyme : Vidmoly() { override val mainUrl: String = "https://vidmoly.me" }
open class GDMirrorbot : PackedPlayerExtractor() { override val name: String = "GDMirrorbot"; override val mainUrl: String = "https://gdmirrorbot.nl" }
open class Jeniusplay : PackedPlayerExtractor() { override val name: String = "Jeniusplay"; override val mainUrl: String = "https://jeniusplay.com" }
open class Mp4Upload : PackedPlayerExtractor() { override val name: String = "Mp4Upload"; override val mainUrl: String = "https://www.mp4upload.com" }
open class OkRuSSL : PackedPlayerExtractor() { override val name: String = "OkRu"; override val mainUrl: String = "https://ok.ru" }
open class OkRuHTTP : OkRuSSL() { override val mainUrl: String = "http://ok.ru" }
open class Streamlare : PackedPlayerExtractor() { override val name: String = "Streamlare"; override val mainUrl: String = "https://streamlare.com" }
open class Voe : PackedPlayerExtractor() { override val name: String = "Voe"; override val mainUrl: String = "https://voe.sx" }
