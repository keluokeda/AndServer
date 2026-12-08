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
 * Generates the [ConfigRegister] class collecting all classes annotated with
 * [com.yanzhenjie.andserver.annotation.Config].
 */
internal class ConfigHandler(private val context: ProcessingContext) {

    fun process() {
        val symbols = context.resolver.getSymbolsWithAnnotation(
            "com.yanzhenjie.andserver.annotation.Config",
        ).filterIsInstance<KSClassDeclaration>().toList()
        if (symbols.isEmpty()) return

        val configMap = LinkedHashMap<String, KSClassDeclaration>()
        for (type in symbols) {
            if (!type.validate()) continue
            val group = type.findAnnotation("Config")?.stringValue("value") ?: "default"
            configMap[group] = type
        }
        if (configMap.isEmpty()) return
        createRegister(configMap)
    }

    private fun KSClassDeclaration.validate(): Boolean {
        val qualifiedName = qualifiedName?.asString() ?: return false

        val superTypesFq = superTypes.map { it.resolve().declaration.qualifiedName?.asString() }.toList()
        if (!superTypesFq.contains(Constants.CONFIG_TYPE)) {
            context.logger.warn(
                "The annotation Config must be used in a subclass of [WebConfig] on $qualifiedName.",
            )
            return false
        }
        return true
    }

    private fun createRegister(configMap: Map<String, KSClassDeclaration>) {
        val map = ClassName.get(Map::class.java)
        val string = ClassName.get(String::class.java)
        val config = className(Constants.CONFIG_TYPE)
        val listType = ParameterizedTypeName.get(map, string, config)

        val mapField = FieldSpec.builder(listType, "mMap", Modifier.PRIVATE).build()
        val rootCode = CodeBlock.builder().addStatement("this.mMap = new \$T<>()", HashMap::class.java)
        for ((group, configClass) in configMap) {
            context.logger.info("------ Processing ${configClass.simpleName.asString()} ------")
            rootCode.addStatement("this.mMap.put(\$S, new \$T())", group, configClass.toClassName())
        }

        val rootMethod = MethodSpec.constructorBuilder()
            .addModifiers(Modifier.PUBLIC)
            .addCode(rootCode.build())
            .build()

        val websiteListType = ParameterizedTypeName.get(
            ClassName.get(List::class.java),
            className(Constants.WEBSITE_TYPE),
        )

        val registerMethod = MethodSpec.methodBuilder("onRegister")
            .addAnnotation(Override::class.java)
            .addModifiers(Modifier.PUBLIC)
            .addParameter(className("android.content.Context"), "context")
            .addParameter(string, "group")
            .addParameter(className(Constants.REGISTER_TYPE), "register")
            .addStatement("\$T config = mMap.get(group)", config)
            .beginControlFlow("if(config == null)")
            .addStatement("config = mMap.get(\$S)", "default")
            .endControlFlow()
            .beginControlFlow("if(config != null)")
            .addStatement("\$T delegate = \$T.newInstance()",
                className(Constants.CONFIG_DELEGATE_TYPE),
                className(Constants.CONFIG_DELEGATE_TYPE))
            .addStatement("config.onConfig(context, delegate)")
            .addStatement("\$T list = delegate.getWebsites()", websiteListType)
            .beginControlFlow("if(list != null && !list.isEmpty())")
            .beginControlFlow("for (\$T website : list)", className(Constants.WEBSITE_TYPE))
            .addStatement("register.addAdapter(website)")
            .endControlFlow()
            .endControlFlow()
            .addStatement("\$T multipart = delegate.getMultipart()",
                className(Constants.CONFIG_MULTIPART_TYPE))
            .addStatement("register.setMultipart(multipart)")
            .endControlFlow()
            .build()

        val adapterClass = TypeSpec.classBuilder("ConfigRegister")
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
