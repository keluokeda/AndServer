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

internal class Patterns {

    private val word = "[a-zA-Z0-9_\\-%s]%s"

    private val path0 = word.format("\\u4e00-\\u9fa5\\.", "*")
    private val path1 = word.format("\\u4e00-\\u9fa5\\.", "+")

    val pathStrict = "((/$path0)|((/$path1)+))|((/$path1)+/)"
    val pathBlurredMaybe =
        "((/$path1)+)(((/$path1)|(/$path1/)|(/\\{$path1})|(/\\{$path1}/))+)"
    val pathBlurredInclude = "/\\{$path1}"

    val pairKey = word.format("", "+")
    private val pairValue = "(.)*"
    val pairKeyValue = "($pairKey)(=)($pairValue)"
    val pairNoKey = "!$pairKey"
    val pairNoValue = "($pairKey)(!=)($path1)"

    fun matchesPathStrict(path: String): Boolean = Regex(pathStrict).matches(path)
    fun matchesPathBlurredMaybe(path: String): Boolean = Regex(pathBlurredMaybe).matches(path)
    fun containsPathBlurred(path: String): Boolean = Regex(pathBlurredInclude).containsMatchIn(path)

    fun matchesPairStrict(pair: String): Boolean =
        Regex(pairKey).matches(pair) || Regex(pairKeyValue).matches(pair) ||
            Regex(pairNoKey).matches(pair) || Regex(pairNoValue).matches(pair)
}
