package com.berg.airapp.day15.platform

import androidx.core.content.FileProvider

/**
 * A distinct provider class for this module's exports.
 *
 * The manifest merger keys `<provider>` nodes by `android:name`, so declaring another
 * `androidx.core.content.FileProvider` collides with the one in `:app` no matter how different
 * the authority is. A subclass gives the module its own node — and its own authority and paths.
 */
class Day15FileProvider : FileProvider()
