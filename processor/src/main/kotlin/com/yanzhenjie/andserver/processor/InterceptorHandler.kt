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

import com.google.devtools.ksp.symbol.KSClassDeclaration
import com.squareup.javapoet.ClassName
import com.squareup.javapoet.CodeBlock
import com.squareup.javapoet.FieldSpec
import com.squareup.javapoet.JavaFile
import com.squareup.javapoet.MethodSpec
import com.squareup.javapoet.ParameterizedTypeName
import com.squareup.javapoet.TypeSpec
import com.yanzhenjie.andserver.processor.util.Constants
import javax.lang.model.element.Modifier

/**
 * Generates the [InterceptorRegister] class collecting all classes annotated with
 * [com.yanzhenjie.andserver.annotation.Interceptor].
 */
internal class InterceptorHandler(private val context: ProcessingContext) {

    fun process() {
        val symbols = context.resolver.getSymbolsWithAnnotation(
            "com.yanzhenjie.andserver.annotation.Interceptor",
        ).filterIsInstance<KSClassDeclaration>().toList()
        if (symbols.isEmpty()) return

        val interceptorMap = LinkedHashMap<String, MutableList<KSClassDeclaration>>()
        for (type in symbols) {
            if (!type.validate()) continue
            val group = type.findAnnotation("Interceptor")?.stringValue("value") ?: "default"
            interceptorMap.getOrPut(group) { mutableListOf() }.add(type)
        }
        if (interceptorMap.isEmpty()) return
        createRegister(interceptorMap)
    }

    private fun KSClassDeclaration.validate(): Boolean {
        val qualifiedName = qualifiedName?.asString() ?: return false

        val superTypesFq = superTypes.map { it.resolve().declaration.qualifiedName?.asString() }.toList()
        if (!superTypesFq.contains(Constants.INTERCEPTOR_TYPE)) {
            context.logger.warn(
                "The annotation Interceptor must be used in a subclass of [HandlerInterceptor] on $qualifiedName.",
            )
            return false
        }
        return true
    }

    private fun createRegister(interceptorMap: Map<String, List<KSClassDeclaration>>) {
        val list = ClassName.get(List::class.java)
        val string = ClassName.get(String::class.java)
        val interceptor = className(Constants.INTERCEPTOR_TYPE)
        val listTypeName = ParameterizedTypeName.get(list, interceptor)
        val mapType = ParameterizedTypeName.get(ClassName.get(Map::class.java), string, listTypeName)

        val mapField = FieldSpec.builder(mapType, "mMap", Modifier.PRIVATE).build()

        val rootCode = CodeBlock.builder().addStatement("this.mMap = new \$T<>()", HashMap::class.java)
        for ((group, interceptorList) in interceptorMap) {
            val groupCode = CodeBlock.builder()
                .addStatement("List<\$T> \$LList = new \$T<>()", interceptor, group, ArrayList::class.java)
            for (type in interceptorList) {
                context.logger.info("------ Processing ${type.simpleName.asString()} ------")
                groupCode.addStatement("\$LList.add(new \$T())", group, type.toClassName())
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
            .addParameter(className("android.content.Context"), "context")
            .addParameter(string, "group")
            .addParameter(className(Constants.REGISTER_TYPE), "register")
            .addStatement("List<\$T> list = mMap.get(group)", interceptor)
            .beginControlFlow("if(list == null)")
            .addStatement("list = new \$T<>()", ArrayList::class.java)
            .endControlFlow()
            .addStatement("List<\$T> defaultList = mMap.get(\$S)", interceptor, "default")
            .beginControlFlow("if(defaultList != null && !defaultList.isEmpty())")
            .addStatement("list.addAll(defaultList)")
            .endControlFlow()
            .beginControlFlow("if(list != null && !list.isEmpty())")
            .beginControlFlow("for (\$T interceptor : list)", interceptor)
            .addStatement("register.addInterceptor(interceptor)")
            .endControlFlow()
            .endControlFlow()
            .build()

        val adapterClass = TypeSpec.classBuilder("InterceptorRegister")
            .addJavadoc(Constants.DOC_EDIT_WARN)
            .addModifiers(Modifier.PUBLIC, Modifier.FINAL)
            .addSuperinterface(className(Constants.ON_REGISTER_TYPE))
            .addField(mapField)
            .addMethod(rootMethod)
            .addMethod(registerMethod)
            .build()

        val javaFile = JavaFile.builder(context.appInfo.registerPackage, adapterClass).build()
        context.write(javaFile)
    }
}
