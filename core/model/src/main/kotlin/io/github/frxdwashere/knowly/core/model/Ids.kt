package io.github.frxdwashere.knowly.core.model

/** Stable identifiers. IDs are opaque strings from wire contracts; never parse them. */
@JvmInline value class DeckId(val value: String)
@JvmInline value class QuestionId(val value: String)
@JvmInline value class ProfileId(val value: String)
@JvmInline value class SessionId(val value: String)
