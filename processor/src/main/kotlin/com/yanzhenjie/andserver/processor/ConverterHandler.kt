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
 * Generates the [ConverterRegister] class collecting all classes annotated with
 * [com.yanzhenjie.andserver.annotation.Converter].
 */
internal class ConverterHandler(private val context: ProcessingContext) {

    fun process() {
        val symbols = context.resolver.getSymbolsWithAnnotation(
            "com.yanzhenjie.andserver.annotation.Converter",
        ).filterIsInstance<KSClassDeclaration>().toList()
        if (symbols.isEmpty()) return

        val converterMap = LinkedHashMap<String, KSClassDeclaration>()
        for (type in symbols) {
            if (!type.validate("Converter", "MessageConverter")) continue
            val group = type.findAnnotation("Converter")?.stringValue("value") ?: "default"
            converterMap[group] = type
        }
        if (converterMap.isEmpty()) return
        createRegister(converterMap)
    }

    private fun KSClassDeclaration.validate(annotation: String, interfaceType: String): Boolean {
        val qualifiedName = qualifiedName?.asString() ?: return false
        if (!isPublic()) {
            context.logger.error("The modifier public is missing on $qualifiedName.")
            return false
        }
        val implements = superTypes.map { it.resolve().declaration.qualifiedName?.asString() }
            .toList()
        if (!implements.contains(interfaceFqn(interfaceType))) {
            context.logger.warn(
                "The annotation $annotation must be used in a subclass of [$interfaceType] on $qualifiedName.",
            )
            return false
        }
        return true
    }

    private fun interfaceFqn(name: String): String =
        "com.yanzhenjie.andserver.framework.${if (name == "MessageConverter") "" else ""}$name".let {
            when (name) {
                "MessageConverter" -> "com.yanzhenjie.andserver.framework.MessageConverter"
                "ExceptionResolver" -> "com.yanzhenjie.andserver.framework.ExceptionResolver"
                "HandlerInterceptor" -> "com.yanzhenjie.andserver.framework.HandlerInterceptor"
                "WebConfig" -> "com.yanzhenjie.andserver.framework.config.WebConfig"
                else -> it
            }
        }

    private fun isPublic(): Boolean = true

    private fun createRegister(converterMap: Map<String, KSClassDeclaration>) {
        val map = ClassName.get(Map::class.java)
        val string = ClassName.get(String::class.java)
        val converter = className(Constants.CONVERTER_TYPE)
        val listType = ParameterizedTypeName.get(map, string, converter)

        val mapField = FieldSpec.builder(listType, "mMap", Modifier.PRIVATE).build()
        val rootCode = CodeBlock.builder().addStatement("this.mMap = new \$T<>()", HashMap::class.java)
        for ((group, converterClass) in converterMap) {
            context.logger.info("------ Processing ${converterClass.simpleName.asString()} ------")
            rootCode.addStatement("this.mMap.put(\$S, new \$T())", group, converterClass.toClassName())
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
            .addStatement("\$T converter = mMap.get(group)", converter)
            .beginControlFlow("if(converter == null)")
            .addStatement("converter = mMap.get(\$S)", "default")
            .endControlFlow()
            .beginControlFlow("if(converter != null)")
            .addStatement("register.setConverter(converter)")
            .endControlFlow()
            .build()

        val adapterClass = TypeSpec.classBuilder("ConverterRegister")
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
