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
package com.yanzhenjie.andserver.processor.util

internal object Utils {

    fun mergeRepeat(parents: Array<String>?, children: Array<String>?, ignoreCap: Boolean): Array<String> {
        val map = LinkedHashMap<String, String>()
        parents?.forEach { map.putIfAbsent(if (ignoreCap) it.lowercase() else it, it) }
        children?.forEach { map.putIfAbsent(if (ignoreCap) it.lowercase() else it, it) }
        return map.values.toTypedArray()
    }

    fun parseMimeType(rawdata: String) {
        val slashIndex = rawdata.indexOf('/')
        val semIndex = rawdata.indexOf(';')
        require(!(slashIndex < 0 && semIndex < 0)) { "Unable to find a sub type." }
        require(!(slashIndex < 0 && semIndex >= 0)) { "Unable to find a sub type." }
        if (slashIndex >= 0) {
            if (semIndex < 0 || slashIndex < semIndex) {
                val primaryType = rawdata.substring(0, slashIndex).trim().lowercase()
                val subType = if (semIndex < 0) {
                    rawdata.substring(slashIndex + 1).trim().lowercase()
                } else {
                    rawdata.substring(slashIndex + 1, semIndex).trim().lowercase()
                }
                require(isValidToken(primaryType)) { "Primary type is invalid." }
                require(isValidToken(subType)) { "Sub type is invalid." }
            } else {
                throw IllegalArgumentException("Unable to find a sub type.")
            }
        } else {
            throw IllegalArgumentException("Unable to find a sub type.")
        }
    }

    private fun isValidToken(s: String): Boolean {
        if (s.isEmpty()) return false
        for (c in s) {
            if (!isTokenChar(c)) return false
        }
        return true
    }

    private fun isTokenChar(c: Char): Boolean =
        c > ' ' && c.code < 127 && "()<>@,;:/[]?=\\\"".indexOf(c) < 0
}
