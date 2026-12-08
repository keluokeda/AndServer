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

import com.google.devtools.ksp.processing.CodeGenerator
import com.google.devtools.ksp.processing.Dependencies
import com.google.devtools.ksp.processing.KSPLogger
import com.google.devtools.ksp.processing.Resolver
import com.google.devtools.ksp.processing.SymbolProcessor
import com.google.devtools.ksp.symbol.KSAnnotated
import com.google.devtools.ksp.symbol.KSFile
import com.squareup.javapoet.JavaFile

/**
 * The single KSP processor replacing the five javac apt processors
 * (Controller, Converter, Interceptor, Resolver, Config).
 */
class AndServerProcessor(
    private val codeGenerator: CodeGenerator,
    private val logger: KSPLogger,
) : SymbolProcessor {

    private var processed = false

    override fun process(resolver: Resolver): List<KSAnnotated> {
        // KSP may invoke this method multiple times (multi-round processing);
        // generate the code only once.
        if (processed) return emptyList()

        val appInfo = AppInfoScanner(resolver, logger).scan()
        if (appInfo == null) {
            processed = true
            return emptyList<KSAnnotated>()
        }

        val context = ProcessingContext(resolver, codeGenerator, logger, appInfo)

        ControllerHandler(context).process()
        ConverterHandler(context).process()
        InterceptorHandler(context).process()
        ResolverHandler(context).process()
        ConfigHandler(context).process()
        processed = true
        return emptyList()
    }
}

/** Shared context passed to the individual handlers. */
internal class ProcessingContext(
    val resolver: Resolver,
    val codeGenerator: CodeGenerator,
    val logger: KSPLogger,
    val appInfo: AppInfoScanner.AppInfo,
) {
    /** Writes a javapoet [JavaFile] through the KSP [CodeGenerator]. */
    fun write(javaFile: JavaFile, vararg sources: com.google.devtools.ksp.symbol.KSNode) {
        val dependencies = if (sources.isEmpty()) {
            Dependencies.ALL_FILES
        } else {
            val files = sources.mapNotNull { node ->
                (node as? com.google.devtools.ksp.symbol.KSDeclaration)?.containingFile
            }
            if (files.isEmpty()) {
                Dependencies.ALL_FILES
            } else {
                Dependencies(false, *files.toTypedArray())
            }
        }
        codeGenerator.createNewFile(
            dependencies,
            javaFile.packageName,
            javaFile.typeSpec.name!!,
            "java",
        ).use { out -> out.write(javaFile.toString().toByteArray(Charsets.UTF_8)) }
    }
}
