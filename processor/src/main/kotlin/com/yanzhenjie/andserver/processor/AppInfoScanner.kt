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
package com.yanzhenjie.andserver.processor

import com.google.devtools.ksp.processing.KSPLogger
import com.google.devtools.ksp.processing.Resolver
import com.google.devtools.ksp.symbol.KSClassDeclaration

/**
 * Finds the class annotated with [com.yanzhenjie.andserver.annotation.AppInfo].
 * The AndServer gradle plugin generates this marker source in the app module,
 * its package name is used as the register package.
 */
internal class AppInfoScanner(
    private val resolver: Resolver,
    private val logger: KSPLogger,
) {

    data class AppInfo(val appId: String, val registerPackage: String)

    fun scan(): AppInfo? {
        val symbols = resolver.getSymbolsWithAnnotation("com.yanzhenjie.andserver.annotation.AppInfo")
        val appClasses = symbols.filterIsInstance<KSClassDeclaration>().toList()
        if (appClasses.isEmpty()) {
            return null
        }
        val appClass = appClasses.first()
        val appId = appClass.findAnnotation("AppInfo")?.argument("value")?.toString().orEmpty()
        if (appId.isEmpty()) {
            logger.warn("The AppInfo annotation has no application id: ${appClass.qualifiedName?.asString()}")
            return null
        }
        return AppInfo(appId, "$appId.andserver.processor.generator")
    }
}
