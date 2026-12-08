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

import com.google.devtools.ksp.symbol.KSAnnotation
import com.google.devtools.ksp.symbol.KSClassDeclaration
import com.google.devtools.ksp.symbol.KSDeclaration
import com.google.devtools.ksp.symbol.KSType
import com.google.devtools.ksp.symbol.KSTypeReference
import com.google.devtools.ksp.symbol.KSValueParameter
import com.squareup.javapoet.ArrayTypeName
import com.squareup.javapoet.ClassName
import com.squareup.javapoet.ParameterizedTypeName
import com.squareup.javapoet.TypeName
import com.yanzhenjie.andserver.processor.cross.CrossOriginInfo
import com.yanzhenjie.andserver.processor.mapping.BasicMapping

// ---------------------------------------------------------------------
// Annotation lookups on all declaration kinds.
// ---------------------------------------------------------------------

internal fun KSDeclaration.findAnnotation(shortName: String): KSAnnotation? =
    annotations.firstOrNull { it.shortName.getShortName() == shortName }

internal fun KSValueParameter.findAnnotation(shortName: String): KSAnnotation? =
    annotations.firstOrNull { it.shortName.getShortName() == shortName }

// ---------------------------------------------------------------------
// Annotation argument readers.
// ---------------------------------------------------------------------

internal fun KSAnnotation.argument(name: String): Any? =
    arguments.firstOrNull { it.name?.asString() == name }?.value

internal fun KSAnnotation.stringArray(name: String): Array<String> {
    val value = argument(name) ?: return emptyArray()
    return when (value) {
        is List<*> -> value.map { it.toString() }.toTypedArray()
        else -> arrayOf(value.toString())
    }
}

internal fun KSAnnotation.booleanTypeAsList(): List<Boolean> {
    val value = argument("booleanType") ?: return emptyList()
    return when (value) {
        is List<*> -> value.map { it.toString().toBoolean() }
        else -> listOf(value.toString().toBoolean())
    }
}

internal fun KSAnnotation.intTypeAsList(): List<Int> {
    val value = argument("intTypeType") ?: return emptyList()
    return when (value) {
        is List<*> -> value.map { it.toString().toInt() }
        else -> listOf(value.toString().toInt())
    }
}

internal fun KSAnnotation.longTypeAsList(): List<Long> {
    val value = argument("longType") ?: return emptyList()
    return when (value) {
        is List<*> -> value.map { it.toString().toLong() }
        else -> listOf(value.toString().toLong())
    }
}

internal fun KSAnnotation.shortTypeAsList(): List<Short> {
    val value = argument("shortType") ?: return emptyList()
    return when (value) {
        is List<*> -> value.map { it.toString().toShort() }
        else -> listOf(value.toString().toShort())
    }
}

internal fun KSAnnotation.floatTypeAsList(): List<Float> {
    val value = argument("floatType") ?: return emptyList()
    return when (value) {
        is List<*> -> value.map { it.toString().toFloat() }
        else -> listOf(value.toString().toFloat())
    }
}

internal fun KSAnnotation.doubleTypeAsList(): List<Double> {
    val value = argument("doubleType") ?: return emptyList()
    return when (value) {
        is List<*> -> value.map { it.toString().toDouble() }
        else -> listOf(value.toString().toDouble())
    }
}

internal fun KSAnnotation.byteTypeAsList(): List<Byte> {
    val value = argument("byteType") ?: return emptyList()
    return when (value) {
        is List<*> -> value.map { it.toString().toByte() }
        else -> listOf(value.toString().toByte())
    }
}

internal fun KSAnnotation.charTypeAsList(): List<Char> {
    val value = argument("charType") ?: return emptyList()
    return when (value) {
        is List<*> -> value.map { it.toString().first() }
        else -> listOf(value.toString().first())
    }
}

internal fun KSAnnotation.stringValue(name: String): String? {
    val value = argument(name) ?: return null
    val text = value.toString()
    return text.ifEmpty { null }
}

internal fun KSAnnotation.booleanValue(name: String): Boolean =
    argument(name)?.toString()?.toBoolean() ?: false

internal fun KSAnnotation.longValue(name: String): Long =
    argument(name)?.toString()?.toLongOrNull() ?: -1L

/** Reads an enum-array argument as the enum constants' simple names. */
internal fun KSAnnotation.enumArrayValue(name: String): Array<String> {
    val value = argument(name) ?: return emptyArray()
    return when (value) {
        is List<*> -> value.map { enumName(it) }.toTypedArray()
        is KSType -> arrayOf(enumName(value.declaration))
        else -> arrayOf(enumName(value))
    }
}

private fun enumName(value: Any?): String = when (value) {
    is KSDeclaration -> value.simpleName.asString()
    is KSType -> value.declaration.simpleName.asString()
    else -> value.toString()
}

// ---------------------------------------------------------------------
// Annotation to model conversions.
// ---------------------------------------------------------------------

/** The single fixed method implied by a mapping annotation short name. */
private fun impliedMethod(annotationShortName: String): String? = when (annotationShortName) {
    "GetMapping" -> "GET"
    "PostMapping" -> "POST"
    "PutMapping" -> "PUT"
    "PatchMapping" -> "PATCH"
    "DeleteMapping" -> "DELETE"
    else -> null // RequestMapping: no implied method
}

internal fun KSAnnotation.toMapping(isRest: Boolean): BasicMapping {
    val shortName = shortName.getShortName()
    val implied = impliedMethod(shortName)
    val methods = if (implied != null) {
        arrayOf(implied)
    } else {
        enumArrayValue("method")
    }
    return BasicMapping(
        value = stringArray("value"),
        path = stringArray("path"),
        methods = methods,
        params = stringArray("params"),
        headers = stringArray("headers"),
        consumes = stringArray("consumes"),
        produces = stringArray("produces"),
        rest = isRest,
    )
}

internal fun KSAnnotation.toCrossOriginInfo(): CrossOriginInfo {
    return CrossOriginInfo(
        value = stringArray("value"),
        origins = stringArray("origins"),
        allowedHeaders = stringArray("allowedHeaders"),
        exposedHeaders = stringArray("exposedHeaders"),
        methods = enumArrayValue("methods"),
        allowCredentials = stringValue("allowCredentials").orEmpty(),
        maxAge = longValue("maxAge"),
    )
}

// ---------------------------------------------------------------------
// KSP types to javapoet TypeNames.
// ---------------------------------------------------------------------

internal val KSDeclaration.packageNameString: String
    get() = packageName.asString()

internal fun KSClassDeclaration.toClassName(): ClassName =
    ClassName.get(packageNameString, simpleName.asString())

/** Creates a javapoet [ClassName] from a fully qualified name. */
internal fun className(fullyQualifiedName: String): ClassName {
    val lastDot = fullyQualifiedName.lastIndexOf('.')
    check(lastDot > 0) { "Invalid fully qualified name: $fullyQualifiedName" }
    return ClassName.get(
        fullyQualifiedName.substring(0, lastDot),
        fullyQualifiedName.substring(lastDot + 1),
    )
}

internal fun KSType.toTypeName(): TypeName {
    val qualifiedName = declaration.qualifiedName?.asString()
        ?: return TypeName.OBJECT
    val name = parseJavaName(qualifiedName) ?: TypeName.OBJECT

    if (arguments.isEmpty() || name !is ClassName) {
        return name
    }
    val typeArguments = arguments.mapNotNull { arg -> arg.type?.resolve()?.toTypeName() }
    if (typeArguments.isEmpty()) {
        return name
    }
    return ParameterizedTypeName.get(name, *typeArguments.toTypedArray())
}

internal fun KSTypeReference.toTypeName(): TypeName = resolve().toTypeName()

private fun parseJavaName(qualifiedName: String): TypeName? = when (qualifiedName) {
    "java.lang.String", "kotlin.String" -> ClassName.get(String::class.java)
    "java.lang.Object", "kotlin.Any" -> ClassName.get(Any::class.java)
    // KSP2 surfaces java.util collections as kotlin collections; map them back
    // to the java equivalents because the generated code is Java.
    "java.util.List", "kotlin.collections.List", "kotlin.collections.MutableList",
        "kotlin.collections.Collection", "kotlin.collections.MutableCollection" ->
        ClassName.get(List::class.java)
    "java.util.Map", "kotlin.collections.Map", "kotlin.collections.MutableMap" ->
        ClassName.get(Map::class.java)
    "java.util.Set", "kotlin.collections.Set", "kotlin.collections.MutableSet" ->
        ClassName.get(java.util.Set::class.java)
    "int", "kotlin.Int" -> TypeName.INT
    "long", "kotlin.Long" -> TypeName.LONG
    "float", "kotlin.Float" -> TypeName.FLOAT
    "double", "kotlin.Double" -> TypeName.DOUBLE
    "boolean", "kotlin.Boolean" -> TypeName.BOOLEAN
    "short", "kotlin.Short" -> TypeName.SHORT
    "byte", "kotlin.Byte" -> TypeName.BYTE
    "char", "kotlin.Char" -> TypeName.CHAR
    "void", "kotlin.Unit" -> TypeName.VOID
    else -> {
        val lastDot = qualifiedName.lastIndexOf('.')
        if (lastDot < 0) {
            null
        } else {
            val packageName = qualifiedName.substring(0, lastDot)
            val simpleName = qualifiedName.substring(lastDot + 1)
            ClassName.get(packageName, simpleName)
        }
    }
}
