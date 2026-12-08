/*
 * Copyright 2026 Zhenjie Yan.
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package com.yanzhenjie.andserver.processor.cross

import com.yanzhenjie.andserver.processor.util.Utils

/** Normalized view of the CrossOrigin annotation. */
internal class CrossOriginInfo(
    private val value: Array<String>,
    private val origins: Array<String>,
    private val allowedHeaders: Array<String>,
    private val exposedHeaders: Array<String>,
    private val methods: Array<String>,
    private val allowCredentials: String,
    private val maxAge: Long,
) {

    fun value(): Array<String> = value

    fun origins(): Array<String> = origins

    fun allowedHeaders(): Array<String> = allowedHeaders

    fun exposedHeaders(): Array<String> = exposedHeaders

    fun methods(): Array<String> = methods

    fun allowCredentials(): String = allowCredentials

    fun maxAge(): Long = maxAge

    companion object {
        val EMPTY = CrossOriginInfo(
            emptyArray(), emptyArray(), emptyArray(), emptyArray(),
            emptyArray(), "", -1,
        )
    }
}

/** Merges a type-level CrossOrigin with a method-level CrossOrigin. */
internal class MergeCrossOrigin(
    private val parent: CrossOriginInfo,
    private val child: CrossOriginInfo,
) {

    private var origins: Array<String>? = null
    private var allowedHeaders: Array<String>? = null
    private var exposedHeaders: Array<String>? = null
    private var methods: Array<String>? = null

    fun origins(): Array<String> {
        origins?.let { return it }
        var pOrigins = parent.origins()
        if (pOrigins.isEmpty()) pOrigins = parent.value()
        var cOrigins = child.origins()
        if (cOrigins.isEmpty()) cOrigins = child.value()
        origins = Utils.mergeRepeat(pOrigins, cOrigins, true)
        return origins!!
    }

    fun allowedHeaders(): Array<String> {
        allowedHeaders?.let { return it }
        allowedHeaders = Utils.mergeRepeat(parent.allowedHeaders(), child.allowedHeaders(), true)
        return allowedHeaders!!
    }

    fun exposedHeaders(): Array<String> {
        exposedHeaders?.let { return it }
        exposedHeaders = Utils.mergeRepeat(parent.exposedHeaders(), child.exposedHeaders(), true)
        return exposedHeaders!!
    }

    fun methods(): Array<String> {
        methods?.let { return it }
        methods = Utils.mergeRepeat(parent.methods(), child.methods(), true)
        return methods!!
    }

    fun allowCredentials(): Boolean {
        val cCredentials = child.allowCredentials()
        if (cCredentials.isNotEmpty()) return cCredentials.toBoolean()

        val pCredentials = parent.allowCredentials()
        if (pCredentials.isNotEmpty()) return pCredentials.toBoolean()

        return true
    }

    fun maxAge(): Long {
        val cMaxAge = child.maxAge()
        if (cMaxAge >= 0) return cMaxAge

        val pMaxAge = parent.maxAge()
        if (pMaxAge >= 0) return pMaxAge

        return 1800
    }
}
