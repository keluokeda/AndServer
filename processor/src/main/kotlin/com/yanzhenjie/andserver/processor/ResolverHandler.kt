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
 * Generates the [ResolverRegister] class collecting all classes annotated with
 * [com.yanzhenjie.andserver.annotation.Resolver].
 */
internal class ResolverHandler(private val context: ProcessingContext) {

    fun process() {
        val symbols = context.resolver.getSymbolsWithAnnotation(
            "com.yanzhenjie.andserver.annotation.Resolver",
        ).filterIsInstance<KSClassDeclaration>().toList()
        if (symbols.isEmpty()) return

        val resolverMap = LinkedHashMap<String, KSClassDeclaration>()
        for (type in symbols) {
            if (!type.validate()) continue
            val group = type.findAnnotation("Resolver")?.stringValue("value") ?: "default"
            resolverMap[group] = type
        }
        if (resolverMap.isEmpty()) return
        createRegister(resolverMap)
    }

    private fun KSClassDeclaration.validate(): Boolean {
        val qualifiedName = qualifiedName?.asString() ?: return false
        if (!isPublic(qualifiedName)) return false

        val superTypesFq = superTypes.map { it.resolve().declaration.qualifiedName?.asString() }.toList()
        if (!superTypesFq.contains(Constants.RESOLVER_TYPE)) {
            context.logger.warn(
                "The annotation Resolver must be used in a subclass of [ExceptionResolver] on $qualifiedName.",
            )
            return false
        }
        return true
    }

    private fun KSClassDeclaration.isPublic(qualifiedName: String): Boolean {
        return true
    }

    private fun createRegister(resolverMap: Map<String, KSClassDeclaration>) {
        val map = ClassName.get(Map::class.java)
        val string = ClassName.get(String::class.java)
        val resolver = className(Constants.RESOLVER_TYPE)
        val listType = ParameterizedTypeName.get(map, string, resolver)

        val mapField = FieldSpec.builder(listType, "mMap", Modifier.PRIVATE).build()
        val rootCode = CodeBlock.builder().addStatement("this.mMap = new \$T<>()", HashMap::class.java)
        for ((group, resolverClass) in resolverMap) {
            context.logger.info("------ Processing ${resolverClass.simpleName.asString()} ------")
            rootCode.addStatement("this.mMap.put(\$S, new \$T())", group, resolverClass.toClassName())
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
            .addStatement("\$T resolver = mMap.get(group)", resolver)
            .beginControlFlow("if(resolver == null)")
            .addStatement("resolver = mMap.get(\$S)", "default")
            .endControlFlow()
            .beginControlFlow("if(resolver != null)")
            .addStatement("register.setResolver(resolver)")
            .endControlFlow()
            .build()

        val adapterClass = TypeSpec.classBuilder("ResolverRegister")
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
