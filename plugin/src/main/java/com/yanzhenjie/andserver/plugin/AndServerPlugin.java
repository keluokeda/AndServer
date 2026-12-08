/*
 * Copyright 2020 Zhenjie Yan.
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
package com.yanzhenjie.andserver.plugin;

import com.android.build.api.variant.AndroidComponentsExtension;
import com.yanzhenjie.andserver.plugin.util.Log;

import org.apache.commons.io.FileUtils;
import org.gradle.api.Plugin;
import org.gradle.api.Project;
import org.gradle.api.tasks.TaskProvider;
import org.jspecify.annotations.NonNull;

import java.io.File;
import java.io.IOException;

/**
 * Created by Zhenjie Yan on 4/10/20.
 */
public class AndServerPlugin implements Plugin<Project> {

    @Override
    public void apply(@NonNull Project project) {
        Log.inject(project);

        AndroidComponentsExtension<?, ?, ?> components =
            project.getExtensions().getByType(AndroidComponentsExtension.class);
        components.onVariants(components.selector().all(), variant -> {
            String appId = getApplicationId(project, variant.getName());

            // Generate a source file annotated with @AppInfo and attach it to the
            // variant's java sources, replacing the old registerJavaGeneratingTask API.
            String packageName = String.format("%s.andserver.plugin.generator", appId);
            String taskName = String.format("generate%sAppInfo", capitalize(variant.getName()));

            TaskProvider<AppInfoGenerator> generate = project.getTasks().register(taskName,
                AppInfoGenerator.class, task -> {
                    task.setGroup("andserver");
                    task.setDescription("Generates the AppInfo marker source for AndServer.");
                    task.getAppId().set(appId);
                    task.getPackageName().set(packageName);
                    task.getOutputDir().set(
                        project.getLayout().getBuildDirectory().dir("generated/source/andServer/" + variant.getName()));
                });

            variant.getSources().getJava().addGeneratedSourceDirectory(
                generate,
                AppInfoGenerator::getOutputDir);

            // Add a marker file named after the application id to the merged assets,
            // replacing the old mergeAssetsProvider().doLast(...) API.
            File markerDir = new File(new File(project.getLayout().getBuildDirectory().get().getAsFile(),
                "generated/andServer/assets"), variant.getName());
            String fileName = appId + ".andserver";
            try {
                FileUtils.forceMkdir(markerDir);
                File target = new File(markerDir, fileName);
                if (!target.exists()) {
                    FileUtils.write(target, fileName);
                }
            } catch (IOException e) {
                throw new RuntimeException("Failed to create AndServer asset marker.", e);
            }
            variant.getSources().getAssets().addStaticSourceDirectory(markerDir.getAbsolutePath());
        });
    }

    /**
     * The plugin can be applied to both application and library modules. In an
     * application module the application id comes from the DSL, in a library
     * module the namespace is used as the identifier, matching the behavior of
     * the legacy variant API.
     */
    private static String getApplicationId(Project project, String variantName) {
        Object android = project.getExtensions().findByName("android");
        if (android == null) {
            throw new IllegalStateException(
                "The AndServer plugin requires the Android application or library plugin.");
        }
        try {
            Object appId = android.getClass().getMethod("getApplicationId").invoke(android);
            return (String) appId;
        } catch (Exception ignored) {
            // library extension, fall back to namespace below.
        }
        try {
            Object namespace = android.getClass().getMethod("getNamespace").invoke(android);
            return (String) namespace;
        } catch (Exception e) {
            throw new IllegalStateException(
                "The AndServer plugin requires the Android application or library plugin.", e);
        }
    }

    public static String capitalize(String text) {
        if (text != null && text.length() > 0) {
            char[] chars = text.toCharArray();
            chars[0] = Character.toUpperCase(chars[0]);
            return new String(chars);
        }
        return text;
    }
}
