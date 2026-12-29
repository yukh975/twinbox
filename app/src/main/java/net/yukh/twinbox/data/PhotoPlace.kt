package net.yukh.twinbox.data

import android.util.Xml
import androidx.exifinterface.media.ExifInterface
import org.xmlpull.v1.XmlPullParser
import java.util.Locale

internal fun ExifInterface.gpsLabel(): String? = latLong?.let { (lat, lon) ->
    if (lat in -90.0..90.0 && lon in -180.0..180.0) {
        String.format(Locale.ROOT, "%.4f°, %.4f°", lat, lon)
    } else null
}

private const val IPTC_CORE = "http://iptc.org/std/Iptc4xmpCore/1.0/xmlns/"
private const val PHOTOSHOP = "http://ns.adobe.com/photoshop/1.0/"

// Only use names embedded in the picture. Do not send coordinates to a geocoder.
internal fun ExifInterface.placeName(): String? {
    val packet = getAttributeBytes(ExifInterface.TAG_XMP) ?: return null
    return try {
        val xml = Xml.newPullParser()
        xml.setFeature(XmlPullParser.FEATURE_PROCESS_DOCDECL, false)
        xml.setInput(packet.inputStream(), null)
        val parts = arrayOfNulls<String>(4)
        fun field(ns: String?, name: String?) = when {
            ns == IPTC_CORE && name == "Location" -> 0
            ns == PHOTOSHOP && name == "City" -> 1
            ns == PHOTOSHOP && name == "State" -> 2
            ns == PHOTOSHOP && name == "Country" -> 3
            else -> -1
        }
        while (xml.nextToken() != XmlPullParser.END_DOCUMENT) {
            if (xml.eventType == XmlPullParser.DOCDECL || xml.depth > 32) return null
            if (xml.eventType != XmlPullParser.START_TAG) continue
            for (i in 0 until xml.attributeCount) {
                val index = field(xml.getAttributeNamespace(i), xml.getAttributeName(i))
                if (index >= 0) parts[index] = xml.getAttributeValue(i)
            }
            val index = field(xml.namespace, xml.name)
            if (index >= 0) parts[index] = xml.nextText()
        }
        parts.filterNotNull().map { it.trim().take(80) }.filter { it.isNotEmpty() }
            .distinct().joinToString(", ").ifEmpty { null }
    } catch (_: Exception) {
        // A malformed optional XMP block must not prevent displaying the image or GPS.
        null
    }
}
