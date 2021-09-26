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

import java.io.Closeable;
import java.io.IOException;
import java.io.InputStream;
import java.net.MalformedURLException;
import java.net.URI;
import java.net.URISyntaxException;
import java.net.URL;
import java.net.URLConnection;
import java.util.HashMap;
import java.util.Map;
import java.util.logging.Level;
import java.util.logging.Logger;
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

/**
 *
 * @author Gavin Boshoff
 */
public class YamlSchemaDefinitionManager {

    private static final Logger LOGGER = Logger.getLogger(YamlSchemaDefinitionManager.class.getName());

    private static final Pattern SCHEMA_URL_PTRN = Pattern.compile("yaml-language-server: ?\\$schema=(.*)");

    enum SchemaLoadResult {
        NO_SCHEMA,
        LOADED_NEW,
        LOADED_CACHE,
        INVALID_URL,
        HTTP_ERROR,
        FTP_ERROR,
        FILE_ERROR,
        OTHER_ERROR
    };

    private static final String[] ALLOWED_SCHEMES = {"http", "https", "ftp", "file"};

    private final Map<String, Schema> schemaCache;
    private final UrlValidator urlValidator;

    YamlSchemaDefinitionManager() {
        this.schemaCache = new HashMap<>();
        this.urlValidator = new UrlValidator(ALLOWED_SCHEMES);
    }

    SchemaLoadResult loadSchema(FileObject file) {
        String schemaLocation;

        schemaLocation = extractSchemaLocation(file);

        if (schemaLocation != null) {
            if (!this.schemaCache.containsKey(schemaLocation)) {
                if (!this.urlValidator.isValid(schemaLocation)) {
                    return SchemaLoadResult.INVALID_URL;
                }

                return loadSchema(schemaLocation);
            } else {
                return SchemaLoadResult.LOADED_CACHE;
            }
        }

        return SchemaLoadResult.NO_SCHEMA;
    }

    Schema getSchema(FileObject file) {
        return this.schemaCache.get(extractSchemaLocation(file));
    }

    private String extractSchemaLocation(FileObject file) {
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
            LOGGER.log(Level.SEVERE, "Failed to read file to extract schema location", ioe);
        }

        return null;
    }

    private SchemaLoadResult loadSchema(String schemaLocation) {
        String locationScheme;

        locationScheme = schemaLocation.substring(0, schemaLocation.indexOf(':'));

        switch (locationScheme) {
            case "http":
            case "https":
                return loadFromUrl(schemaLocation);
            case "ftp":
                return loadFromFtp(schemaLocation);
            case "file":
                return loadFromFile(schemaLocation);
            default:
                return SchemaLoadResult.INVALID_URL;
        }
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
            LOGGER.log(Level.INFO, "Failed to load schema from URL: " + schemaUrl, ioe);
            return SchemaLoadResult.HTTP_ERROR;
        }
    }

    private SchemaLoadResult loadFromFtp(String schemaFtp) {
        InputStream inputStream = null;

        try {
            URLConnection urlConnection;
            JSONObject rawSchema;
            Schema schema;

            urlConnection = new URL(schemaFtp).openConnection();
            inputStream = urlConnection.getInputStream();

            rawSchema = new JSONObject(new JSONTokener(inputStream));
            schema = SchemaLoader.load(rawSchema);

            this.schemaCache.put(schemaFtp, schema);

            return SchemaLoadResult.LOADED_NEW;
        } catch (MalformedURLException mue) {
            LOGGER.log(Level.INFO, "FTP Location malformed: " + schemaFtp, mue);
            return SchemaLoadResult.INVALID_URL;
        } catch (IOException ioe) {
            LOGGER.log(Level.INFO, "Failed to load schema from FTP: " + schemaFtp, ioe);
            return SchemaLoadResult.FTP_ERROR;
        } finally {
            silentClose(inputStream);
        }
    }

    private SchemaLoadResult loadFromFile(String schemaFile) {
        InputStream inputStream = null;

        try {
            URLConnection urlConnection;
            JSONObject rawSchema;
            Schema schema;

            urlConnection = new URI(schemaFile).toURL().openConnection();
            inputStream = urlConnection.getInputStream();

            rawSchema = new JSONObject(new JSONTokener(inputStream));
            schema = SchemaLoader.load(rawSchema);

            this.schemaCache.put(schemaFile, schema);

            return SchemaLoadResult.LOADED_NEW;
        } catch (URISyntaxException | MalformedURLException ex) {
            LOGGER.log(Level.INFO, "FILE Location malformed: " + schemaFile, ex);
            return SchemaLoadResult.INVALID_URL;
        } catch (IOException ioe) {
            LOGGER.log(Level.INFO, "Failed to load schema from FILE: " + schemaFile, ioe);
            return SchemaLoadResult.FILE_ERROR;
        } finally {
            silentClose(inputStream);
        }
    }

    private void silentClose(Closeable... closeables) {
        for (Closeable closeable : closeables) {
            if (closeable != null) {
                try {
                    closeable.close();
                } catch (IOException ioe) {
                    // Ignore error (silent)
                }
            }
        }
    }
}
