package com.fujimonitor.core

/**
 * A camera setting value.
 *
 * [raw] is the wire/protocol representation, [label] is what the UI shows.
 */
data class PropertyValue(val raw: String, val label: String)
