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
package com.yanzhenjie.andserver.processor.mapping

/**
 * A [Mapping] created from the arguments of a mapping annotation
 * (any of RequestMapping/GetMapping/...) already resolved to plain strings.
 */
internal class BasicMapping(
    private val value: Array<String>,
    private val path: Array<String>,
    private val methods: Array<String>,
    private val params: Array<String>,
    private val headers: Array<String>,
    private val consumes: Array<String>,
    private val produces: Array<String>,
    private val rest: Boolean,
) : Mapping {

    override fun value(): Array<String> = value

    override fun path(): Array<String> = path

    override fun method(): Array<String> = methods

    override fun params(): Array<String> = params

    override fun headers(): Array<String> = headers

    override fun consumes(): Array<String> = consumes

    override fun produces(): Array<String> = produces

    override fun isRest(): Boolean = rest

    companion object {
        /** A mapping with no rules, used when a controller has no type-level mapping. */
        fun nullMapping(rest: Boolean): BasicMapping = BasicMapping(
            value = emptyArray(),
            path = emptyArray(),
            methods = emptyArray(),
            params = emptyArray(),
            headers = emptyArray(),
            consumes = emptyArray(),
            produces = emptyArray(),
            rest = rest,
        )
    }
}
