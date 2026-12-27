package dev.tidebox.app.data.api

import kotlinx.serialization.KSerializer
import kotlinx.serialization.SerializationException
import kotlinx.serialization.builtins.nullable
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import kotlinx.serialization.json.JsonDecoder
import kotlinx.serialization.json.JsonNull

/**
 * Decodes an optional field and turns a value of an unexpected shape into
 * null instead of failing the whole response. Used for the photo metadata,
 * which every file listing carries: a camera or a GPS block the app does not
 * understand must never break the Files tab.
 */
abstract class TolerantSerializer<T : Any>(private val inner: KSerializer<T>) : KSerializer<T?> {
    private val nullable = inner.nullable
    override val descriptor: SerialDescriptor = nullable.descriptor

    override fun deserialize(decoder: Decoder): T? {
        val json = decoder as? JsonDecoder ?: return decoder.decodeSerializableValue(nullable)
        val element = json.decodeJsonElement()
        if (element is JsonNull) return null
        return try {
            json.json.decodeFromJsonElement(inner, element)
        } catch (_: SerializationException) {
            null
        } catch (_: IllegalArgumentException) {
            null
        }
    }

    override fun serialize(encoder: Encoder, value: T?) = encoder.encodeSerializableValue(nullable, value)
}

object TolerantInt : TolerantSerializer<Int>(Int.serializer())
object TolerantDouble : TolerantSerializer<Double>(Double.serializer())
object TolerantString : TolerantSerializer<String>(String.serializer())
object TolerantCamera : TolerantSerializer<PhotoCamera>(PhotoCamera.serializer())
object TolerantExposure : TolerantSerializer<PhotoExposure>(PhotoExposure.serializer())
object TolerantGps : TolerantSerializer<PhotoGps>(PhotoGps.serializer())
object TolerantPlace : TolerantSerializer<PhotoPlace>(PhotoPlace.serializer())
