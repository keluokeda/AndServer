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

import com.yanzhenjie.andserver.processor.util.Utils

/** Merges a type-level mapping with a method-level mapping. */
internal class Merge(
    private val parent: Mapping,
    private val child: Mapping,
) : Mapping {

    private var paths: Array<String>? = null
    private var methods: Array<String>? = null
    private var params: Array<String>? = null
    private var headers: Array<String>? = null
    private var consumes: Array<String>? = null
    private var produces: Array<String>? = null

    override fun value(): Array<String> = path()

    override fun path(): Array<String> {
        paths?.let { return it }

        var pPaths = parent.path()
        if (pPaths.isEmpty()) pPaths = parent.value()
        var cPaths = child.path()
        if (cPaths.isEmpty()) cPaths = child.value()

        val result: Array<String> = when {
            pPaths.isNotEmpty() -> {
                val pathList = ArrayList<String>()
                for (pPath in pPaths) {
                    for (cPath in cPaths) {
                        val path = pPath + cPath
                        pathList.add(path)
                        addCopyPath(pathList, path)
                    }
                }
                pathList.toTypedArray()
            }
            cPaths.isNotEmpty() -> {
                val pathList = ArrayList<String>()
                for (cPath in cPaths) {
                    pathList.add(cPath)
                    addCopyPath(pathList, cPath)
                }
                pathList.toTypedArray()
            }
            else -> cPaths
        }

        paths = Utils.mergeRepeat(result, null, false)
        return paths!!
    }

    private fun addCopyPath(pathList: MutableList<String>, path: String) {
        if (path.endsWith("/")) {
            if (path.length > 1) {
                pathList.add(path.substring(0, path.length - 1))
            }
        } else {
            pathList.add("$path/")
        }
    }

    override fun method(): Array<String> {
        methods?.let { return it }
        val merged = Utils.mergeRepeat(parent.method(), child.method(), true)
        methods = if (merged.isEmpty()) arrayOf("GET") else merged
        return methods!!
    }

    override fun params(): Array<String> {
        params?.let { return it }
        params = Utils.mergeRepeat(parent.params(), child.params(), false)
        return params!!
    }

    override fun headers(): Array<String> {
        headers?.let { return it }
        headers = Utils.mergeRepeat(parent.headers(), child.headers(), true)
        return headers!!
    }

    override fun consumes(): Array<String> {
        consumes?.let { return it }
        consumes = Utils.mergeRepeat(parent.consumes(), child.consumes(), true)
        return consumes!!
    }

    override fun produces(): Array<String> {
        produces?.let { return it }
        produces = Utils.mergeRepeat(parent.produces(), child.produces(), true)
        return produces!!
    }

    override fun isRest(): Boolean = parent.isRest() || child.isRest()
}
