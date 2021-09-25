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

import com.google.re2j.Matcher;
import com.google.re2j.Pattern;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import org.everit.json.schema.Schema;
import org.everit.json.schema.ValidationException;
import org.json.JSONObject;
import org.openide.filesystems.FileObject;
import org.openide.util.Exceptions;
import org.yaml.snakeyaml.Yaml;

/**
 * This wraps the violation validation since the library used raises exceptions and the translator serves as exactly
 * that, in order to map the schema violations that are detected.
 *
 * @author Gavin Boshoff
 */
public class YamlSchemaViolationTranslator {

    private static final Pattern TKN_EXTR_KEY_PTRN = Pattern.compile("extraneous key \\[(.*)\\]");
    private static final Pattern TKN_SPLIT_PTRN = Pattern.compile("/");

    private final YamlSchemaDefinitionManager schemaManager;
    private final Yaml yamlHandler;

    YamlSchemaViolationTranslator(YamlSchemaDefinitionManager schemaManager) {
        this.schemaManager = schemaManager;
        this.yamlHandler = new Yaml();
    }

    List<Violation> translate(FileObject file) {
        JSONObject jsonFromYaml;
        Schema yamlSchema;

        try {
            yamlSchema = this.schemaManager.getSchema(file);
            jsonFromYaml = yamlToJson(file.asText());

            return executeValidation(file, yamlSchema, jsonFromYaml);
        } catch (Exception ex) {
            Exceptions.printStackTrace(ex);
            return Collections.emptyList();
        }
    }

    private JSONObject yamlToJson(String yamlString) {
        Map<String, Object> yamlDoc;

        yamlDoc = this.yamlHandler.load(yamlString);

        return new JSONObject(yamlDoc);
    }

    private List<Violation> executeValidation(FileObject file, Schema yamlSchema, JSONObject jsonObj)
            throws IOException {

        try {
            yamlSchema.validate(jsonObj);

            // If there isn't an exception, there is no violation
            return Collections.emptyList();
        } catch (ValidationException ve) {
            List<Violation> violations;

            violations = new ArrayList<>();
            extractViolation(ve, violations);

            if (!violations.isEmpty()) {
                mapViolations(file, violations);
            }

            return violations;
        }
    }

    private void extractViolation(ValidationException ve, List<Violation> violations) {
        if (ve == null) return;

        if (ve.getCausingExceptions().isEmpty()) {
            Violation violation;

            violation = new Violation();
            violation.setMessage(ve.getErrorMessage());
            violation.setPointer(ve.getPointerToViolation());

            violations.add(violation);
        } else {
            ve.getCausingExceptions()
                    .forEach(causingEx -> extractViolation(causingEx, violations));
        }
    }

    private void mapViolations(FileObject file, List<Violation> violations) throws IOException {
        for (Violation violation : violations) {
            Iterator<String> tokens;
            Token token;

            int matchedIndices = -1;
            int tokenIndex = 0;

            tokens = pointerTokens(violation).iterator();
            if (!tokens.hasNext()) {
                continue;
            }

            token = new Token(tokens.next());

            if (token.index) {
                tokenIndex = token.asInt();
                matchedIndices = -1;
            }

            List<String> fileLines = file.asLines();
            String line;

            for (int lIdx = 0; lIdx < fileLines.size(); lIdx++) {
                line = fileLines.get(lIdx);
                if (token.index) {
                    token = new Token(tokens.next());

                    do {
                        if (matchesIndexToken(line, token)) {
                            matchedIndices++;

                            if (matchedIndices < tokenIndex && ++lIdx < fileLines.size()) {
                                line = fileLines.get(lIdx);
                            } else {
                                break;
                            }
                        } else if (++lIdx < fileLines.size()) {
                            line = fileLines.get(lIdx);
                        } else {
                            break;
                        }
                    } while (true);

                    if (tokens.hasNext()) {
                        token = new Token(tokens.next());

                        if (token.index) {
                            tokenIndex = token.asInt();
                            matchedIndices = -1;
                        }
                    } else {
                        violation.setLine(lIdx);
                        break;
                    }
                } else if (matchesToken(line, token)) {
                    if (tokens.hasNext()) {
                        token = new Token(tokens.next());

                        if (token.index) {
                            tokenIndex = token.asInt();
                            matchedIndices = -1;
                        }
                    } else {
                        violation.setLine(lIdx);
                        break;
                    }
                }
            }
        }
    }

    private List<String> pointerTokens(Violation violation) {
        List<String> tokens;

        tokens = new ArrayList<>(Arrays.asList(TKN_SPLIT_PTRN.split(violation.getPointer(), 0)));
        tokens.remove(0); // Remove the first pointer (#)

        // Check if there is an additional pointer in the message
        Matcher extraKey = TKN_EXTR_KEY_PTRN.matcher(violation.getMessage());
        if (extraKey.find()) {
            tokens.add(extraKey.group(1));
        }

        return tokens;
    }

    private boolean matchesIndexToken(String line, Token token) {
        char[] lineChars;
        char lc;

        lineChars = line.toCharArray();
        for (int cIdx = 0; cIdx < lineChars.length; cIdx++) {
            lc = lineChars[cIdx];

            if (lc == ' ' || lc == '\t' || Character.isWhitespace(lc)) {
                continue;
            }

            if (lc == '-' && (cIdx + 1 < lineChars.length)) {
                cIdx++;
                for (; cIdx < lineChars.length; cIdx++) {
                    lc = lineChars[cIdx];

                    if (lc == ' ' || lc == '\t' || Character.isWhitespace(lc)) {
                        continue;
                    }

                    if (lc == token.chars[0]) {
                        return tokenMatches(token, lineChars, lc, cIdx);
                    }
                }
            }
        }

        return false;
    }

    private boolean matchesToken(String line, Token token) {
        char[] lineChars;
        char lc;

        lineChars = line.toCharArray();
        for (int cIdx = 0; cIdx < lineChars.length; cIdx++) {
            lc = lineChars[cIdx];

            if (lc == ' ' || lc == '\t' || Character.isWhitespace(lc)) {
                continue;
            }

            if (lc == '-' || lc == '#') {
                return false;
            }

            if (lc == token.chars[0]) {
                return tokenMatches(token, lineChars, lc, cIdx);
            }
        }

        return false;
    }

    private boolean tokenMatches(Token token, char[] lineChars, char lc, int cIdx) {
        if (cIdx + token.chars.length >= lineChars.length) {
            return false;
        }

        for (int tIdx = 1; tIdx < token.chars.length; tIdx++) {
            if (lineChars[cIdx + tIdx] != token.chars[tIdx]) {
                return false;
            }
        }

        lc = lineChars[cIdx + token.chars.length];

        return lc == ':' || lc == ' ';
    }

    static class Violation {

        private String pointer;
        private String message;
        private int line;

        private Violation() {}

        public String getMessage() {
            return message;
        }

        public void setMessage(String message) {
            this.message = message;
        }

        public String getPointer() {
            return pointer;
        }

        public void setPointer(String pointer) {
            this.pointer = pointer;
        }

        public int getLine() {
            return line;
        }

        public void setLine(int line) {
            this.line = line;
        }

        @Override
        public String toString() {
            return "Violation{" + "pointer=" + pointer + ", message=" + message + ", line=" + line + '}';
        }
    }

    private static class Token {

        private final boolean index;
        private final String token;
        private final char[] chars;

        private Token(String token) {
            this.token = token;
            this.chars = tokenChars(token);
            this.index = this.isIndexToken(this.chars);
        }

        private int asInt() {
            return Integer.parseInt(this.token);
        }

        private char[] tokenChars(String token) {
            if (token.indexOf('~') > 0 || token.indexOf("\\") > 0) {
                // Unescape the token (watch out for double escape). See org.everit.json.schema.JSONPointer#escape
                String newToken;
                int prevLen = 0;

                newToken = token;
                while (prevLen != newToken.length()) {
                    prevLen = newToken.length();
                    newToken = newToken.replace("~1", "/")
                            .replace("~0", "~")
                            .replace("\\\"", "\"")
                            .replace("\\\\", "\\");
                }

                return newToken.toCharArray();
            } else {
                return token.toCharArray();
            }
        }

        private boolean isIndexToken(char[] token) {
            int idx = 0;

            while (idx < token.length) {
                if (token[idx] < '0' || token[idx] > '9') {
                    return false;
                }

                idx++;
            }

            return true;
        }
    }
}
