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
import com.google.devtools.ksp.symbol.KSFunctionDeclaration
import com.google.devtools.ksp.symbol.KSNode
import com.google.devtools.ksp.symbol.KSPropertyDeclaration
import com.google.devtools.ksp.symbol.KSType
import com.google.devtools.ksp.symbol.KSValueParameter
import com.squareup.javapoet.ArrayTypeName
import com.squareup.javapoet.ClassName
import com.squareup.javapoet.CodeBlock
import com.squareup.javapoet.FieldSpec
import com.squareup.javapoet.JavaFile
import com.squareup.javapoet.MethodSpec
import com.squareup.javapoet.ParameterizedTypeName
import com.squareup.javapoet.TypeName
import com.squareup.javapoet.TypeSpec
import com.yanzhenjie.andserver.processor.cross.CrossOriginInfo
import com.yanzhenjie.andserver.processor.cross.MergeCrossOrigin
import com.yanzhenjie.andserver.processor.mapping.BasicMapping
import com.yanzhenjie.andserver.processor.mapping.Mapping
import com.yanzhenjie.andserver.processor.mapping.Merge
import com.yanzhenjie.andserver.processor.util.Constants
import com.yanzhenjie.andserver.processor.util.Patterns
import com.yanzhenjie.andserver.processor.util.Utils
import java.io.ByteArrayInputStream
import java.io.InputStream
import java.util.Locale
import javax.lang.model.element.Modifier

/**
 * Generates the Handler/Adapter/Register classes for all controllers, replacing
 * the old ControllerProcessor.
 */
internal class ControllerHandler(private val context: ProcessingContext) {

    private val patterns = Patterns()
    private val hashCodes = ArrayList<Int>()

    // Frequently used javapoet types, resolved once.
    private val string = ClassName.get(String::class.java)
    private val stringArray = ArrayTypeName.of(String::class.java)
    private val intArray = ArrayTypeName.of(Int::class.java)
    private val longArray = ArrayTypeName.of(Long::class.java)
    private val floatArray = ArrayTypeName.of(Float::class.java)
    private val doubleArray = ArrayTypeName.of(Double::class.java)
    private val booleanArray = ArrayTypeName.of(Boolean::class.java)
    private val stringList = ParameterizedTypeName.get(ClassName.get(List::class.java), string)

    private val contextType = className("android.content.Context")
    private val textUtils = className("android.text.TextUtils")
    private val typeWrapper = className("${Constants.PACKAGE_NAME}.util.TypeWrapper")
    private val mediaType = className("${Constants.PACKAGE_NAME}.util.MediaType")
    private val onRegisterType = className(Constants.ON_REGISTER_TYPE)
    private val registerType = className(Constants.REGISTER_TYPE)

    private val bodyMissing = className(Constants.BODY_MISSING)
    private val cookieMissing = className(Constants.COOKIE_MISSING)
    private val paramMissing = className(Constants.PARAM_MISSING)
    private val headerMissing = className(Constants.HEADER_MISSING)
    private val pathMissing = className(Constants.PATH_MISSING)
    private val paramError = className(Constants.PARAM_ERROR)

    private val adapterType = className(Constants.ADAPTER_TYPE)
    private val mappingAdapterType = className(Constants.MAPPING_ADAPTER_TYPE)
    private val mappingHandlerType = className(Constants.MAPPING_HANDLER_TYPE)
    private val viewType = className(Constants.VIEW_TYPE)
    private val viewObjectType = className(Constants.VIEW_TYPE_OBJECT)
    private val converterType = className(Constants.CONVERTER_TYPE)

    private val requestType = className(Constants.REQUEST_TYPE)
    private val multipartRequestType = className(Constants.MULTIPART_REQUEST_TYPE)
    private val responseType = className(Constants.RESPONSE_TYPE)
    private val httpMethodType = className(Constants.HTTP_METHOD_TYPE)
    private val sessionType = className(Constants.SESSION_TYPE)
    private val requestBodyType = className(Constants.REQUEST_BODY_TYPE)
    private val multipartFileType = className(Constants.MULTIPART_FILE_TYPE)
    private val multipartFileArray = ArrayTypeName.of(multipartFileType)
    private val multipartFileList = ParameterizedTypeName.get(ClassName.get(List::class.java), multipartFileType)

    private val additionType = className(Constants.ADDITION_TYPE)
    private val crossOriginType = className(Constants.CROSS_ORIGIN_TYPE)
    private val mappingType = className(Constants.MAPPING_TYPE)
    private val mimeTypeMapping = className(Constants.MIME_MAPPING_TYPE)
    private val methodMapping = className(Constants.METHOD_MAPPING_TYPE)
    private val pairMappingType = className(Constants.PAIR_MAPPING_TYPE)
    private val pathMappingType = className(Constants.PATH_MAPPING_TYPE)
    private val mappingListType = ParameterizedTypeName.get(
        ClassName.get(Map::class.java), mappingType, className(Constants.HANDLER_TYPE),
    )

    fun process() {
        val mappingAnnotations = listOf(
            "RequestMapping", "GetMapping", "PostMapping", "PutMapping", "PatchMapping", "DeleteMapping",
        ).map { "com.yanzhenjie.andserver.annotation.$it" }

        val controllers = LinkedHashMap<KSClassDeclaration, MutableList<KSFunctionDeclaration>>()
        for (annotationName in mappingAnnotations) {
            val symbols = context.resolver.getSymbolsWithAnnotation(annotationName).toList()
            for (node in symbols) {
                val function = node as? KSFunctionDeclaration ?: continue
                val controller = function.parentDeclaration as? KSClassDeclaration ?: continue

                val hasRestController = controller.findAnnotation("RestController") != null
                val hasController = controller.findAnnotation("Controller") != null
                if (!hasRestController && !hasController) {
                    context.logger.warn(
                        "Controller/RestController annotations may be missing on " +
                            "${controller.qualifiedName?.asString()}.",
                    )
                    continue
                }
                controllers.getOrPut(controller) { mutableListOf() }.add(function)
            }
        }

        if (controllers.isNotEmpty()) {
            createHandlerAdapter(controllers)
        }
    }

    // -----------------------------------------------------------------
    // Adapter and register generation.
    // -----------------------------------------------------------------

    private fun createHandlerAdapter(controllers: Map<KSClassDeclaration, List<KSFunctionDeclaration>>) {
        val adapterMap = LinkedHashMap<String, MutableList<String>>()
        for ((type, functions) in controllers) {
            val typeName = type.qualifiedName!!.asString()
            val typeMapping = getTypeMapping(type)
            validateMapping(typeMapping, typeName)

            val typeCrossOrigin = type.findAnnotation("CrossOrigin")?.toCrossOriginInfo()

            val controllerType = ClassName.get(type.packageNameString, type.simpleName.asString())
            val hostField = FieldSpec.builder(controllerType, "mHost", Modifier.PRIVATE).build()
            val mappingField = FieldSpec.builder(mappingListType, "mMappingMap", Modifier.PRIVATE).build()

            val rootCode = CodeBlock.builder()
                .addStatement("this.mHost = new \$T()", type.toClassName())
                .addStatement("this.mMappingMap = new \$T<>()", LinkedHashMap::class.java)

            for (function in functions) {
                val methodMapping = getExecuteMapping(function)
                val host = "$typeName#${function.simpleName.asString()}()"
                validateExecuteMapping(methodMapping, host)

                val mergedMapping = Merge(typeMapping, methodMapping)

                rootCode.beginControlFlow("")
                    .addStatement("\$T mapping = new \$T()", mappingType, mappingType)
                addMapping(rootCode, mergedMapping)

                val addition = function.findAnnotation("Addition")
                rootCode.add("").addStatement("\$T addition = new \$T()", additionType, additionType)
                addAddition(rootCode, addition)

                val executeCrossOrigin = function.findAnnotation("CrossOrigin")?.toCrossOriginInfo()
                if (typeCrossOrigin == null && executeCrossOrigin == null) {
                    rootCode.add("").addStatement("\$T crossOrigin = null", crossOriginType)
                } else {
                    rootCode.add("").addStatement("\$T crossOrigin = new \$T()", crossOriginType, crossOriginType)
                    val mergedCrossOrigin = MergeCrossOrigin(
                        typeCrossOrigin ?: CrossOriginInfo.EMPTY,
                        executeCrossOrigin ?: CrossOriginInfo.EMPTY,
                    )
                    addCrossOrigin(rootCode, mergedCrossOrigin)
                }

                val handlerName = createHandler(type, function, mergedMapping.path(), mergedMapping.isRest())
                rootCode.addStatement("\$L handler = new \$L(mHost, mapping, addition, crossOrigin)",
                    handlerName, handlerName)
                    .addStatement("mMappingMap.put(mapping, handler)")
                    .endControlFlow()
            }

            val rootMethod = MethodSpec.constructorBuilder()
                .addModifiers(Modifier.PUBLIC)
                .addCode(rootCode.build())
                .build()

            val mappingMethod = MethodSpec.methodBuilder("getMappingMap")
                .addAnnotation(Override::class.java)
                .addModifiers(Modifier.PROTECTED)
                .returns(mappingListType)
                .addStatement("return mMappingMap")
                .build()

            val hostMethod = MethodSpec.methodBuilder("getHost")
                .addAnnotation(Override::class.java)
                .addModifiers(Modifier.PROTECTED)
                .returns(controllerType)
                .addStatement("return mHost")
                .build()

            val adapterPackageName = type.packageNameString
            val className = "${type.simpleName.asString()}Adapter"
            val adapterClass = TypeSpec.classBuilder(className)
                .addJavadoc(Constants.DOC_EDIT_WARN)
                .addModifiers(Modifier.PUBLIC, Modifier.FINAL)
                .superclass(mappingAdapterType)
                .addField(hostField)
                .addField(mappingField)
                .addMethod(rootMethod)
                .addMethod(mappingMethod)
                .addMethod(hostMethod)
                .build()

            context.write(JavaFile.builder(adapterPackageName, adapterClass).build(), type)

            val group = getGroup(type)
            adapterMap.getOrPut(group) { mutableListOf() }.add("$adapterPackageName.$className")
        }

        if (adapterMap.isNotEmpty()) {
            createRegister(adapterMap)
        }
    }

    private fun createRegister(adapterMap: Map<String, List<String>>) {
        val listTypeName = ParameterizedTypeName.get(ClassName.get(List::class.java), adapterType)
        val mapType = ParameterizedTypeName.get(ClassName.get(Map::class.java), string, listTypeName)
        val mapField = FieldSpec.builder(mapType, "mMap", Modifier.PRIVATE).build()

        val rootCode = CodeBlock.builder().addStatement("this.mMap = new \$T<>()", HashMap::class.java)
        for ((group, adapterList) in adapterMap) {
            val groupCode = CodeBlock.builder()
                .addStatement("List<\$T> \$LList = new \$T<>()", adapterType, group, ArrayList::class.java)
            for (adapterName in adapterList) {
                groupCode.addStatement("\$LList.add(new \$T())", group, ClassName.bestGuess(adapterName))
            }
            rootCode.add(groupCode.build())
            rootCode.addStatement("this.mMap.put(\$S, \$LList)", group, group)
        }

        val rootMethod = MethodSpec.constructorBuilder()
            .addModifiers(Modifier.PUBLIC)
            .addCode(rootCode.build())
            .build()

        val registerMethod = MethodSpec.methodBuilder("onRegister")
            .addAnnotation(Override::class.java)
            .addModifiers(Modifier.PUBLIC)
            .addParameter(contextType, "context")
            .addParameter(string, "group")
            .addParameter(registerType, "register")
            .addStatement("List<\$T> list = mMap.get(group)", adapterType)
            .beginControlFlow("if(list == null)")
            .addStatement("list = new \$T<>()", ArrayList::class.java)
            .endControlFlow()
            .addStatement("List<\$T> defaultList = mMap.get(\$S)", adapterType, "default")
            .beginControlFlow("if(defaultList != null && !defaultList.isEmpty())")
            .addStatement("list.addAll(defaultList)")
            .endControlFlow()
            .beginControlFlow("if(list != null && !list.isEmpty())")
            .beginControlFlow("for (\$T adapter : list)", adapterType)
            .addStatement("register.addAdapter(adapter)")
            .endControlFlow()
            .endControlFlow()
            .build()

        val handlerClass = TypeSpec.classBuilder("AdapterRegister")
            .addJavadoc(Constants.DOC_EDIT_WARN)
            .addModifiers(Modifier.PUBLIC, Modifier.FINAL)
            .addSuperinterface(onRegisterType)
            .addField(mapField)
            .addMethod(rootMethod)
            .addMethod(registerMethod)
            .build()

        context.write(JavaFile.builder(context.appInfo.registerPackage, handlerClass).build())
    }

    // -----------------------------------------------------------------
    // Mapping reading and validation.
    // -----------------------------------------------------------------

    private fun getTypeMapping(type: KSClassDeclaration): Mapping {
        val isRest = type.findAnnotation("ResponseBody") != null
            || type.findAnnotation("RestController") != null

        val annotation = MAPPING_ANNOTATIONS.firstNotNullOfOrNull { type.findAnnotation(it) }
            ?: return BasicMapping.nullMapping(isRest)
        return annotation.toMapping(isRest)
    }

    private fun getExecuteMapping(function: KSFunctionDeclaration): Mapping {
        val isRest = function.findAnnotation("ResponseBody") != null
        val annotation = MAPPING_ANNOTATIONS.firstNotNullOfOrNull { function.findAnnotation(it) }
            ?: throw IllegalStateException(
                "No mapping annotation on ${function.qualifiedName?.asString()}",
            )
        return annotation.toMapping(isRest)
    }

    private fun validateMapping(mapping: Mapping, host: String) {
        var paths = mapping.path()
        if (paths.isEmpty()) paths = mapping.value()
        for (path in paths) {
            val valid = patterns.matchesPathStrict(path) || patterns.matchesPathBlurredMaybe(path)
            require(valid) { "The format of path [$path] is wrong on $host." }
        }

        for (param in mapping.params()) {
            require(patterns.matchesPairStrict(param)) { "The format of param [$param] is wrong on $host." }
        }
        for (header in mapping.headers()) {
            require(patterns.matchesPairStrict(header)) { "The format of header [$header] is wrong on $host." }
        }
        for (consume in mapping.consumes()) {
            try {
                Utils.parseMimeType(consume)
            } catch (e: RuntimeException) {
                throw IllegalArgumentException("The format of consume [$consume] is wrong on $host.", e)
            }
        }
        for (produce in mapping.produces()) {
            try {
                Utils.parseMimeType(produce)
            } catch (e: RuntimeException) {
                throw IllegalArgumentException("The format of produce [$produce] is wrong on $host.", e)
            }
        }
    }

    private fun validateExecuteMapping(mapping: Mapping, host: String) {
        var paths = mapping.path()
        if (paths.isEmpty()) paths = mapping.value()
        require(paths.isNotEmpty()) { "The path value of method cannot be empty on $host." }
        validateMapping(mapping, host)
    }

    // -----------------------------------------------------------------
    // Mapping/CrossOrigin/Addition serialization into code.
    // -----------------------------------------------------------------

    private fun addMapping(builder: CodeBlock.Builder, mapping: Mapping) {
        val pathArray = mapping.path()
        builder.add("").addStatement("\$T path = new \$T()", pathMappingType, pathMappingType)
        for (path in pathArray) {
            builder.addStatement("path.addRule(\$S)", path)
        }
        builder.addStatement("mapping.setPath(path)")

        val methodArray = mapping.method()
        builder.add("").addStatement("\$T method = new \$T()", methodMapping, methodMapping)
        for (method in methodArray) {
            builder.addStatement("method.addRule(\$S)", method)
        }
        builder.addStatement("mapping.setMethod(method)")

        val paramArray = mapping.params()
        if (paramArray.isNotEmpty()) {
            builder.add("").addStatement("\$T param = new \$T()", pairMappingType, pairMappingType)
            for (param in paramArray) {
                builder.addStatement("param.addRule(\$S)", param)
            }
            builder.addStatement("mapping.setParam(param)")
        }

        val headerArray = mapping.headers()
        if (headerArray.isNotEmpty()) {
            builder.add("").addStatement("\$T header = new \$T()", pairMappingType, pairMappingType)
            for (header in headerArray) {
                builder.addStatement("header.addRule(\$S)", header)
            }
            builder.addStatement("mapping.setHeader(header)")
        }

        val consumeArray = mapping.consumes()
        if (consumeArray.isNotEmpty()) {
            builder.add("").addStatement("\$T consume = new \$T()", mimeTypeMapping, mimeTypeMapping)
            for (consume in consumeArray) {
                builder.addStatement("consume.addRule(\$S)", consume)
            }
            builder.addStatement("mapping.setConsume(consume)")
        }

        val produceArray = mapping.produces()
        if (produceArray.isNotEmpty()) {
            builder.add("").addStatement("\$T produce = new \$T()", mimeTypeMapping, mimeTypeMapping)
            for (produce in produceArray) {
                builder.addStatement("produce.addRule(\$S)", produce)
            }
            builder.addStatement("mapping.setProduce(produce)")
        }
    }

    private fun addAddition(builder: CodeBlock.Builder, addition: KSAnnotation?) {
        if (addition == null) return

        var stringType = addition.stringArray("stringType")
        if (stringType.isEmpty()) {
            stringType = addition.stringArray("value")
        }
        builder.add("")
            .addStatement("String[] stringType = new String[]{\$L}", stringType.joinToString(", ") { "\"$it\"" })
            .addStatement("addition.setStringType(stringType)")

        val booleanType = addition.booleanTypeAsList()
        builder.add("")
            .addStatement("boolean[] booleanType = new boolean[]{\$L}", booleanType.joinToString(", "))
            .addStatement("addition.setBooleanType(booleanType)")

        val intType = addition.intTypeAsList()
        builder.add("")
            .addStatement("int[] intType = new int[]{\$L}", intType.joinToString(", "))
            .addStatement("addition.setIntType(intType)")

        val longType = addition.longTypeAsList()
        builder.add("")
            .addStatement("long[] longType = new long[]{\$L}", longType.joinToString(", ") { "${it}L" })
            .addStatement("addition.setLongType(longType)")

        val shortType = addition.shortTypeAsList()
        builder.add("")
            .addStatement("short[] shortType = new short[]{\$L}", shortType.joinToString(", "))
            .addStatement("addition.setShortType(shortType)")

        val floatType = addition.floatTypeAsList()
        builder.add("")
            .addStatement("float[] floatType = new float[]{\$L}", floatType.joinToString(", ") { "${it}F" })
            .addStatement("addition.setFloatType(floatType)")

        val doubleType = addition.doubleTypeAsList()
        builder.add("")
            .addStatement("double[] doubleType = new double[]{\$L}", doubleType.joinToString(", ") { "${it}D" })
            .addStatement("addition.setDoubleType(doubleType)")

        val byteType = addition.byteTypeAsList()
        builder.add("")
            .addStatement("byte[] byteType = new byte[]{\$L}", byteType.joinToString(", "))
            .addStatement("addition.setByteType(byteType)")

        val charType = addition.charTypeAsList()
        builder.add("")
            .addStatement("char[] charType = new char[]{\$L}", charType.joinToString(", ") { "'$it'" })
            .addStatement("addition.setCharType(charType)")
    }

    private fun addCrossOrigin(builder: CodeBlock.Builder, crossOrigin: MergeCrossOrigin) {
        val origins = crossOrigin.origins()
        builder.add("")
            .addStatement("String[] origins = new String[]{\$L}", origins.joinToString(", ") { "\"$it\"" })
            .addStatement("crossOrigin.setOrigins(origins)")

        val allowedHeaders = crossOrigin.allowedHeaders()
        builder.add("")
            .addStatement("String[] allowedHeaders = new String[]{\$L}",
                allowedHeaders.joinToString(", ") { "\"$it\"" })
            .addStatement("crossOrigin.setAllowedHeaders(allowedHeaders)")

        val exposedHeaders = crossOrigin.exposedHeaders()
        builder.add("")
            .addStatement("String[] exposedHeaders = new String[]{\$L}",
                exposedHeaders.joinToString(", ") { "\"$it\"" })
            .addStatement("crossOrigin.setExposedHeaders(exposedHeaders)")

        val methods = crossOrigin.methods()
        builder.add("")
            .addStatement("\$T[] methods = new \$T[]{\$L}", httpMethodType, httpMethodType,
                methods.joinToString(", ") { "HttpMethod.$it" })
            .addStatement("crossOrigin.setMethods(methods)")

        val allowCredentials = crossOrigin.allowCredentials()
        builder.add("").addStatement("crossOrigin.setAllowCredentials(\$L)", allowCredentials)

        val maxAge = crossOrigin.maxAge()
        builder.addStatement("crossOrigin.setMaxAge(\$L)", maxAge)
    }

    // -----------------------------------------------------------------
    // Handler generation.
    // -----------------------------------------------------------------

    /**
     * Creates a Handler class for the given mapping method and returns the
     * generated class simple name.
     */
    private fun createHandler(
        type: KSClassDeclaration,
        function: KSFunctionDeclaration,
        paths: Array<String>,
        isRest: Boolean,
    ): String {
        val hostField = FieldSpec.builder(Any::class.java, "mHost", Modifier.PRIVATE).build()

        val rootMethod = MethodSpec.constructorBuilder()
            .addModifiers(Modifier.PUBLIC)
            .addParameter(Any::class.java, "host")
            .addParameter(mappingType, "mapping")
            .addParameter(additionType, "addition")
            .addParameter(crossOriginType, "crossOrigin")
            .addStatement("super(host, mapping, addition, crossOrigin)")
            .addStatement("this.mHost = host")
            .build()

        val handleCode = CodeBlock.builder()
            .addStatement("\$T context = (\$T)request.getAttribute(\$T.ANDROID_CONTEXT)",
                contextType, contextType, requestType)
            .addStatement("String httpPath = request.getPath()")
            .addStatement("\$T httpMethod = request.getMethod()", httpMethodType)
            .add("")
            .addStatement("Object converterObj = request.getAttribute(\$T.HTTP_MESSAGE_CONVERTER)", requestType)
            .addStatement("\$T converter = null", converterType)
            .beginControlFlow("if (converterObj != null && converterObj instanceof \$T)", converterType)
            .addStatement("converter = (\$T)converterObj", converterType)
            .endControlFlow()
            .add("")
            .addStatement("\$T multiRequest = null", multipartRequestType)
            .beginControlFlow("if (request instanceof \$T)", multipartRequestType)
            .addStatement("multiRequest = (\$T) request", multipartRequestType)
            .endControlFlow()
            .add("")
            .addStatement("\$T requestBody = null", requestBodyType)
            .beginControlFlow("if (httpMethod.allowBody())")
            .addStatement("requestBody = request.getBody()")
            .endControlFlow()
            .add("")
            .addStatement("\$T<String, String> pathMap = getPathVariable(httpPath)", Map::class.java)
            .add("")
            .add("/** ---------- Building Parameters ---------- **/ ")
            .add("")

        val host = "${type.qualifiedName!!.asString()}#${function.simpleName.asString()}()"
        val paramBuild = StringBuilder()
        val parameters = function.parameters
        for ((i, parameter) in parameters.withIndex()) {
            buildParameter(handleCode, paramBuild, type, function, parameter, i, paths, host)
        }

        val executeName = function.simpleName.asString()
        val returnTypeName = function.returnType?.resolve()?.toTypeName()
        val isVoid = returnTypeName == TypeName.VOID
        val parameterList = paramBuild.toString()
        if (isVoid) {
            handleCode.addStatement("((\$T)mHost).\$L(\$L)", type.toClassName(), executeName, parameterList)
        } else {
            handleCode.addStatement("Object o = ((\$T)mHost).\$L(\$L)", type.toClassName(), executeName, parameterList)
        }
        handleCode.addStatement("return new \$T(\$L, \$L)", viewObjectType, isRest, if (isVoid) "null" else "o")

        val handleMethod = MethodSpec.methodBuilder("onHandle")
            .addAnnotation(Override::class.java)
            .addModifiers(Modifier.PROTECTED)
            .returns(viewType)
            .addParameter(requestType, "request")
            .addParameter(responseType, "response")
            .addException(Throwable::class.java)
            .addCode(handleCode.build())
            .build()

        val packageName = type.packageNameString
        val capitalized = executeName.replaceFirstChar { it.uppercase() }
        var className = "${type.simpleName.asString()}${capitalized}Handler"
        var suffix = 0
        while (hashCodes.contains(className.hashCode())) {
            suffix++
            className = "${type.simpleName.asString()}${capitalized}Handler$suffix"
        }
        hashCodes.add(className.hashCode())

        val handlerClass = TypeSpec.classBuilder(className)
            .addJavadoc(Constants.DOC_EDIT_WARN)
            .addModifiers(Modifier.PUBLIC, Modifier.FINAL)
            .superclass(mappingHandlerType)
            .addField(hostField)
            .addMethod(rootMethod)
            .addMethod(handleMethod)
            .build()

        context.write(JavaFile.builder(packageName, handlerClass).build(), function)
        return className
    }

    private fun buildParameter(
        handleCode: CodeBlock.Builder,
        paramBuild: StringBuilder,
        type: KSClassDeclaration,
        function: KSFunctionDeclaration,
        parameter: KSValueParameter,
        i: Int,
        paths: Array<String>,
        host: String,
    ) {
        val typeName = parameter.type.resolve().toTypeName()

        when (typeName.toString()) {
            contextType.toString() -> {
                appendParam(paramBuild, "context")
                return
            }
            requestType.toString() -> {
                appendParam(paramBuild, "request")
                return
            }
            responseType.toString() -> {
                appendParam(paramBuild, "response")
                return
            }
            sessionType.toString() -> {
                handleCode.add("").addStatement("\$T session\$L = request.getValidSession()", sessionType, i)
                appendParam(paramBuild, "session$i")
                return
            }
            requestBodyType.toString() -> {
                appendParam(paramBuild, "requestBody")
                return
            }
        }

        val requestHeader = parameter.findAnnotation("RequestHeader")
        if (requestHeader != null) {
            require(isBasicType(typeName)) {
                "The RequestHeader annotation only supports [String, int, long, float, double, boolean] on $host."
            }

            var name = requestHeader.stringValue("name")
            if (name == null) name = requestHeader.stringValue("value")
            require(!name.isNullOrEmpty()) { "The name of param is null on $host." }

            val defaultValue = requestHeader.stringValue("defaultValue").orEmpty()

            handleCode.add("").addStatement("String header\$LStr = request.getHeader(\$S)", i, name)
            if (requestHeader.booleanValue("required") && defaultValue.isEmpty()) {
                handleCode.beginControlFlow("if (\$T.isEmpty(header\$LStr))", textUtils, i)
                    .addStatement("throw new \$T(\$S)", headerMissing, name)
                    .endControlFlow()
            } else {
                handleCode.beginControlFlow("if (\$T.isEmpty(header\$LStr))", textUtils, i)
                    .addStatement("header\$LStr = \$S", i, defaultValue)
                    .endControlFlow()
            }

            createBasicParameter(handleCode, typeName, "header", i)
            assignmentBasicParameter(handleCode, typeName, "header", i)

            appendParam(paramBuild, "header$i")
            return
        }

        val cookieValue = parameter.findAnnotation("CookieValue")
        if (cookieValue != null) {
            require(typeName == string) { "CookieValue can only be used with [String] on $host." }

            var name = cookieValue.stringValue("name")
            if (name == null) name = cookieValue.stringValue("value")
            require(!name.isNullOrEmpty()) { "The name of cookie is null on $host." }

            val defaultValue = cookieValue.stringValue("defaultValue").orEmpty()

            handleCode.add("").addStatement("String cookie\$L = request.getCookieValue(\$S)", i, name)
            if (cookieValue.booleanValue("required") && defaultValue.isEmpty()) {
                handleCode.beginControlFlow("if (\$T.isEmpty(cookie\$L))", textUtils, i)
                    .addStatement("throw new \$T(\$S)", cookieMissing, name)
                    .endControlFlow()
            } else {
                handleCode.beginControlFlow("if (\$T.isEmpty(cookie\$L))", textUtils, i)
                    .addStatement("cookie\$L = \$S", i, defaultValue)
                    .endControlFlow()
            }

            appendParam(paramBuild, "cookie$i")
            return
        }

        val pathVariable = parameter.findAnnotation("PathVariable")
        if (pathVariable != null) {
            require(isBasicType(typeName)) {
                "The PathVariable annotation only supports " +
                    "[String, int, long, float, double, boolean] on $host."
            }

            var name = pathVariable.stringValue("name")
            if (name == null) name = pathVariable.stringValue("value")
            require(!name.isNullOrEmpty()) { "The name of path is null on $host." }

            val defaultValue = pathVariable.stringValue("defaultValue").orEmpty()

            var isBlurred = false
            for (path in paths) {
                if (patterns.matchesPathBlurredMaybe(path) && patterns.containsPathBlurred(path)) {
                    isBlurred = true
                }
            }
            require(isBlurred) {
                "The PathVariable annotation must have a blurred path, " +
                    "for example [/project/{name}]. The error occurred on $host."
            }

            handleCode.add("").addStatement("String path\$LStr = pathMap.get(\$S)", i, name)

            if (pathVariable.booleanValue("required") && defaultValue.isEmpty()) {
                handleCode.beginControlFlow("if (\$T.isEmpty(path\$LStr))", textUtils, i)
                    .addStatement("throw new \$T(\$S)", pathMissing, name)
                    .endControlFlow()
            } else {
                handleCode.beginControlFlow("if (\$T.isEmpty(path\$LStr))", textUtils, i)
                    .addStatement("path\$LStr = \$S", i, defaultValue)
                    .endControlFlow()
            }

            createBasicParameter(handleCode, typeName, "path", i)
            assignmentBasicParameter(handleCode, typeName, "path", i)

            appendParam(paramBuild, "path$i")
            return
        }

        val queryParam = parameter.findAnnotation("QueryParam")
        if (queryParam != null) {
            val isBasicType = isBasicType(typeName)
            val isBasicArrayType = isBasicArrayType(typeName)
            require(isBasicType || isBasicArrayType) {
                "The QueryParam annotation only supports " +
                    "[String, int, long, float, double, boolean] on $host."
            }

            var name = queryParam.stringValue("name")
            if (name == null) name = queryParam.stringValue("value")
            require(!name.isNullOrEmpty()) { "The name of param is null on $host." }

            val defaultValue = queryParam.stringValue("defaultValue").orEmpty()

            if (isBasicType) {
                handleCode.add("").addStatement("String param\$LStr = request.getQuery(\$S)", i, name)
                if (queryParam.booleanValue("required") && defaultValue.isEmpty()) {
                    handleCode.beginControlFlow("if (\$T.isEmpty(param\$LStr))", textUtils, i)
                        .addStatement("throw new \$T(\$S)", paramMissing, name)
                        .endControlFlow()
                } else {
                    handleCode.beginControlFlow("if (\$T.isEmpty(param\$LStr))", textUtils, i)
                        .addStatement("param\$LStr = \$S", i, defaultValue)
                        .endControlFlow()
                }

                createBasicParameter(handleCode, typeName, "param", i)
                assignmentBasicParameter(handleCode, typeName, "param", i)
            } else {
                handleCode.add("")
                    .addStatement("\$T param\$LList = request.getQueries(\$S)", stringList, i, name)
                if (queryParam.booleanValue("required") && defaultValue.isEmpty()) {
                    handleCode.beginControlFlow("if (param\$LList == null || param\$LList.isEmpty())", i)
                        .addStatement("throw new \$T(\$S)", paramMissing, name)
                        .endControlFlow()
                } else {
                    handleCode.beginControlFlow("if (param\$LList == null || param\$LList.isEmpty())", i)
                        .addStatement("param\$LList = new \$T<>()", ArrayList::class.java)
                        .addStatement("param\$LList.add(\$S)", defaultValue)
                        .endControlFlow()
                }

                createBasicArrayParameter(handleCode, typeName, i)
                assignmentBasicArrayParameter(handleCode, typeName, i)
            }

            appendParam(paramBuild, "param$i")
            return
        }

        val requestParam = parameter.findAnnotation("RequestParam")
        if (requestParam != null) {
            val isFile = typeName == multipartFileType || typeName == multipartFileArray
            val isBasicType = isBasicType(typeName)
            val isBasicArrayType = isBasicArrayType(typeName)

            var name = requestParam.stringValue("name")
            if (name == null) name = requestParam.stringValue("value")
            require(!name.isNullOrEmpty()) { "The name of param is null on $host." }

            val defaultValue = requestParam.stringValue("defaultValue").orEmpty()

            handleCode.add("")
            if (isFile) {
                if (typeName == multipartFileType) {
                    handleCode.addStatement("\$T param\$L = null", multipartFileType, i)
                        .beginControlFlow("if (multiRequest != null)")
                        .addStatement("param\$L = multiRequest.getFile(\$S)", i, name)
                        .endControlFlow()
                    if (requestParam.booleanValue("required")) {
                        handleCode.beginControlFlow("if (param\$L == null)", i)
                            .addStatement("throw new \$T(\$S)", paramMissing, name)
                            .endControlFlow()
                    }
                } else {
                    handleCode.addStatement("\$T param\$LList = null", multipartFileList, i)
                        .beginControlFlow("if (multiRequest != null)")
                        .addStatement("param\$LList = multiRequest.getFiles(\$S)", i, name)
                        .endControlFlow()
                    if (requestParam.booleanValue("required")) {
                        handleCode.beginControlFlow("if (param\$LList == null || param\$LList.isEmpty())", i)
                            .addStatement("throw new \$T(\$S)", paramMissing, name)
                            .endControlFlow()
                    }

                    handleCode.addStatement("int param\$LListSize = param\$LList.size()", i)
                        .addStatement("\$T[] param\$L = new \$T[param\$LListSize]", multipartFileType, i,
                            multipartFileType, i)
                        .beginControlFlow("if(param\$LListSize > 0)", i)
                        .addStatement("param\$LList.toArray(param\$L)", i)
                        .endControlFlow()
                }
            } else if (isBasicType) {
                handleCode.addStatement("String param\$LStr = request.getParameter(\$S)", i, name)

                if (requestParam.booleanValue("required") && defaultValue.isEmpty()) {
                    handleCode.beginControlFlow("if (\$T.isEmpty(param\$LStr))", textUtils, i)
                        .addStatement("throw new \$T(\$S)", paramMissing, name)
                        .endControlFlow()
                } else {
                    handleCode.beginControlFlow("if (\$T.isEmpty(param\$LStr))", textUtils, i)
                        .addStatement("param\$LStr = \$S", i, defaultValue)
                        .endControlFlow()
                }

                createBasicParameter(handleCode, typeName, "param", i)
                assignmentBasicParameter(handleCode, typeName, "param", i)
            } else if (isBasicArrayType) {
                handleCode.addStatement("\$T param\$LList = request.getParameters(\$S)", stringList, i, name)

                if (requestParam.booleanValue("required") && defaultValue.isEmpty()) {
                    handleCode.beginControlFlow("if (param\$LList == null || param\$LList.isEmpty())", i)
                        .addStatement("throw new \$T(\$S)", paramMissing, name)
                        .endControlFlow()
                } else {
                    handleCode.beginControlFlow("if (param\$LList == null || param\$LList.isEmpty())", i)
                        .addStatement("param\$LList = new \$T<>()", ArrayList::class.java)
                        .addStatement("param\$LList.add(\$S)", defaultValue)
                        .endControlFlow()
                }

                createBasicArrayParameter(handleCode, typeName, i)
                assignmentBasicArrayParameter(handleCode, typeName, i)
            } else {
                handleCode.addStatement("String param\$LStr = request.getParameter(\$S)", i, name)

                if (requestParam.booleanValue("required") && defaultValue.isEmpty()) {
                    handleCode.beginControlFlow("if (\$T.isEmpty(param\$LStr))", textUtils, i)
                        .addStatement("throw new \$T(\$S)", paramMissing, name)
                        .endControlFlow()
                } else {
                    handleCode.beginControlFlow("if (\$T.isEmpty(param\$LStr))", textUtils, i)
                        .addStatement("param\$LStr = \$S", i, defaultValue)
                        .endControlFlow()
                }

                val wrapperType = ParameterizedTypeName.get(typeWrapper, typeName)
                handleCode.addStatement("\$T param\$L = null", typeName, i)
                    .beginControlFlow("if (converter != null && !\$T.isEmpty(param\$LStr))", textUtils, i)
                    .addStatement("byte[] data = param\$LStr.getBytes()", i)
                    .addStatement("\$T stream = new \$T(data)", InputStream::class.java,
                        ByteArrayInputStream::class.java)
                    .addStatement("\$T mimeType = \$T.TEXT_PLAIN", mediaType, mediaType)
                    .addStatement("\$T type = new \$T(){}.getType()", java.lang.reflect.Type::class.java, wrapperType)
                    .addStatement("param\$L = converter.convert(stream, mimeType, type)", i)
                    .endControlFlow()
            }

            appendParam(paramBuild, "param$i")
            return
        }

        val formPart = parameter.findAnnotation("FormPart")
        if (formPart != null) {
            var name = formPart.stringValue("name")
            if (name == null) name = formPart.stringValue("value")
            require(!name.isNullOrEmpty()) { "The name of param is null on $host." }

            handleCode.add("")
            if (typeName == multipartFileType) {
                handleCode.addStatement("\$T param\$L = null", multipartFileType, i)
                    .beginControlFlow("if (multiRequest != null)")
                    .addStatement("param\$L = multiRequest.getFile(\$S)", i, name)
                    .endControlFlow()
                if (formPart.booleanValue("required")) {
                    handleCode.beginControlFlow("if (param\$L == null)", i)
                        .addStatement("throw new \$T(\$S)", paramMissing, name)
                        .endControlFlow()
                }
            } else if (typeName == multipartFileArray) {
                handleCode.addStatement("\$T param\$LList = null", multipartFileList, i)
                    .beginControlFlow("if (multiRequest != null)")
                    .addStatement("param\$LList = multiRequest.getFiles(\$S)", i, name)
                    .endControlFlow()
                if (formPart.booleanValue("required")) {
                    handleCode.beginControlFlow("if (param\$LList == null || param\$LList.isEmpty())", i)
                        .addStatement("throw new \$T(\$S)", paramMissing, name)
                        .endControlFlow()
                }

                handleCode.addStatement("int param\$LListSize = param\$LList.size()", i)
                    .addStatement("\$T[] param\$L = new \$T[param\$LListSize]", multipartFileType, i,
                        multipartFileType, i)
                    .beginControlFlow("if(param\$LListSize > 0)", i)
                    .addStatement("param\$LList.toArray(param\$L)", i)
                    .endControlFlow()
            } else {
                val wrapperType = ParameterizedTypeName.get(typeWrapper, typeName)
                handleCode.addStatement("\$T param\$L = null", typeName, i)
                    .beginControlFlow("if (converter != null && multiRequest != null)")
                    .addStatement("\$T param\$LType = new \$T(){}.getType()",
                        java.lang.reflect.Type::class.java, i, wrapperType)
                    .addStatement("\$T param\$LFile = multiRequest.getFile(\$S)", multipartFileType, i, name)
                    .beginControlFlow("if (param\$LFile != null)", i)
                    .addStatement("\$T stream = param\$LFile.getStream()", InputStream::class.java, i)
                    .addStatement("\$T mimeType = param\$LFile.getContentType()", mediaType, i)
                    .addStatement("param\$L = converter.convert(stream, mimeType, param\$LType)", i, i)
                    .endControlFlow()
                    .beginControlFlow("if (param\$L == null)", i)
                    .addStatement("String param\$LStr = multiRequest.getParameter(\$S)", i, name)
                    .beginControlFlow("if (!\$T.isEmpty(param\$LStr))", textUtils, i)
                    .addStatement("byte[] data = param\$LStr.getBytes()", i)
                    .addStatement("\$T stream = new \$T(data)", InputStream::class.java,
                        ByteArrayInputStream::class.java)
                    .addStatement("\$T mimeType = \$T.TEXT_PLAIN", mediaType, mediaType)
                    .addStatement("param\$L = converter.convert(stream, mimeType, param\$LType)", i, i)
                    .endControlFlow()
                    .endControlFlow()
                    .endControlFlow()

                if (formPart.booleanValue("required")) {
                    handleCode.beginControlFlow("if (param\$L == null)", i)
                        .addStatement("throw new \$T(\$S)", paramMissing, name)
                        .endControlFlow()
                }
            }
            appendParam(paramBuild, "param$i")
            return
        }

        val requestBody = parameter.findAnnotation("RequestBody")
        if (requestBody != null) {
            handleCode.add("")

            if (typeName == string) {
                handleCode.addStatement("String body\$L = requestBody.string()", i)
            } else {
                val wrapperType = ParameterizedTypeName.get(typeWrapper, typeName)
                handleCode.addStatement("\$T body\$L = null", typeName, i)
                    .beginControlFlow("if (converter != null && requestBody != null)")
                    .addStatement("\$T body\$LType = new \$T(){}.getType()",
                        java.lang.reflect.Type::class.java, i, wrapperType)
                    .addStatement("\$T stream = requestBody.stream()", InputStream::class.java)
                    .addStatement("\$T mimeType = requestBody.contentType()", mediaType)
                    .addStatement("body\$L = converter.convert(stream, mimeType, body\$LType)", i, i)
                    .endControlFlow()
            }

            if (requestBody.booleanValue("required")) {
                handleCode.beginControlFlow("if (body\$L == null)", i)
                    .addStatement("throw new \$T()", bodyMissing)
                    .endControlFlow()
            }

            appendParam(paramBuild, "body$i")
            return
        }

        throw IllegalStateException("The parameter type [$typeName] is not supported on $host.")
    }

    private fun appendParam(paramBuild: StringBuilder, name: String) {
        if (paramBuild.isNotEmpty()) {
            paramBuild.append(", ")
        }
        paramBuild.append(name)
    }

    private fun getGroup(type: KSClassDeclaration): String {
        val controller = type.findAnnotation("Controller")
        if (controller != null) {
            return controller.stringValue("value") ?: "default"
        }
        val restController = type.findAnnotation("RestController")
        if (restController != null) {
            return restController.stringValue("value") ?: "default"
        }
        throw IllegalStateException("The type is not a Controller: $type.")
    }

    // -----------------------------------------------------------------
    // Basic type helpers.
    // -----------------------------------------------------------------

    private fun isBasicType(typeName: TypeName): Boolean =
        typeName == string || typeName == TypeName.INT || typeName == TypeName.LONG ||
            typeName == TypeName.FLOAT || typeName == TypeName.DOUBLE || typeName == TypeName.BOOLEAN

    private fun createBasicParameter(builder: CodeBlock.Builder, type: TypeName, name: String, index: Int) {
        val box = if (type.isBoxedPrimitive) type else type.box()
        builder.addStatement("\$T \$L\$L = null", box, name, index)
    }

    private fun assignmentBasicParameter(builder: CodeBlock.Builder, type: TypeName, name: String, index: Int) {
        builder.beginControlFlow("try")
        val box = if (type.isBoxedPrimitive) type else type.box()
        builder.addStatement("\$L\$L = \$T.valueOf(\$L\$LStr)", name, index, box, name, index)
        builder.nextControlFlow("catch (Throwable e)")
            .addStatement("throw new \$T(e)", paramError)
            .endControlFlow()
    }

    private fun isBasicArrayType(typeName: TypeName): Boolean =
        typeName == stringArray || typeName == intArray || typeName == longArray ||
            typeName == floatArray || typeName == doubleArray || typeName == booleanArray

    private fun createBasicArrayParameter(builder: CodeBlock.Builder, type: TypeName, index: Int) {
        val component = (type as ArrayTypeName).componentType
        builder.addStatement("\$T[] param\$L = new \$T[param\$LList.size()]", component, index, component, index)
    }

    private fun assignmentBasicArrayParameter(builder: CodeBlock.Builder, type: TypeName, index: Int) {
        builder.beginControlFlow("try")
        val component = (type as ArrayTypeName).componentType
        val box = if (component.isBoxedPrimitive) component else component.box()
        builder.beginControlFlow("for(int i = 0; i < param\$LList.size(); i++)", index)
            .addStatement("param\$L[i] = \$T.valueOf(param\$LList.get(i))", index, box, index)
            .endControlFlow()
        builder.nextControlFlow("catch (Throwable e)")
            .addStatement("throw new \$T(e)", paramError)
            .endControlFlow()
    }

    companion object {
        val MAPPING_ANNOTATIONS = listOf(
            "RequestMapping", "GetMapping", "PostMapping", "PutMapping", "PatchMapping", "DeleteMapping",
        )
    }
}
