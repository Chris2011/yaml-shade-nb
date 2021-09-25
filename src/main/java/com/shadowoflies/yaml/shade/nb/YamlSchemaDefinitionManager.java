/*
 * Copyright 2021 the original author or authors.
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

package com.shadowoflies.yaml.shade.nb;

import java.io.IOException;
import java.util.HashMap;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.apache.commons.validator.routines.UrlValidator;
import org.apache.hc.client5.http.classic.methods.HttpGet;
import org.apache.hc.client5.http.impl.classic.CloseableHttpClient;
import org.apache.hc.client5.http.impl.classic.CloseableHttpResponse;
import org.apache.hc.client5.http.impl.classic.HttpClients;
import org.apache.hc.core5.http.HttpEntity;
import org.apache.hc.core5.http.HttpStatus;
import org.everit.json.schema.Schema;
import org.everit.json.schema.loader.SchemaLoader;
import org.json.JSONObject;
import org.json.JSONTokener;
import org.openide.filesystems.FileObject;
import org.openide.util.Exceptions;

/**
 *
 * @author Gavin Boshoff
 */
public class YamlSchemaDefinitionManager {

    private static final Pattern SCHEMA_URL_PTRN = Pattern.compile("yaml-language-server: ?\\$schema=(.*)");

    enum SchemaLoadResult { NO_SCHEMA, LOADED_NEW, LOADED_CACHE, INVALID_URL, HTTP_ERROR, OTHER_ERROR };

    private final Map<String, Schema> schemaCache;
    private final UrlValidator urlValidator;

    YamlSchemaDefinitionManager() {
        this.schemaCache = new HashMap<>();
        this.urlValidator = UrlValidator.getInstance();
    }

    SchemaLoadResult loadSchema(FileObject file) {
        String schemaUrl;

        schemaUrl = extractSchemaUrl(file);

        if (schemaUrl != null) {
            if (!this.schemaCache.containsKey(schemaUrl)) {
                if (!this.urlValidator.isValid(schemaUrl)) {
                    return SchemaLoadResult.INVALID_URL;
                }

                return loadFromUrl(schemaUrl);
            } else {
                return SchemaLoadResult.LOADED_CACHE;
            }
        }

        return SchemaLoadResult.NO_SCHEMA;
    }

    Schema getSchema(FileObject file) {
        return this.schemaCache.get(extractSchemaUrl(file));
    }

    private String extractSchemaUrl(final FileObject file) {
        try {
            Matcher matcher;

            for (String line : file.asLines()) {
                if (line.charAt(0) == '#') {
                    matcher = SCHEMA_URL_PTRN.matcher(line);
                    if (matcher.find()) {
                        return matcher.group(1);
                    }
                }
            }
        } catch (IOException ioe) {
            Exceptions.printStackTrace(ioe);
        }

        return null;
    }

    private SchemaLoadResult loadFromUrl(String schemaUrl) {
        try (CloseableHttpClient httpClient = HttpClients.createMinimal()) {
            try (CloseableHttpResponse response = httpClient.execute(new HttpGet(schemaUrl))) {

                if (response.getCode() == HttpStatus.SC_OK) {
                    JSONObject rawSchema;
                    HttpEntity entity;
                    Schema schema;

                    entity = response.getEntity();
                    rawSchema = new JSONObject(new JSONTokener(entity.getContent()));
                    schema = SchemaLoader.load(rawSchema);

                    this.schemaCache.put(schemaUrl, schema);

                    return SchemaLoadResult.LOADED_NEW;
                } else {
                    return SchemaLoadResult.HTTP_ERROR;
                }
            }
        } catch (IOException ioe) {
            Exceptions.printStackTrace(ioe);
            return SchemaLoadResult.HTTP_ERROR;
        }
    }
}
