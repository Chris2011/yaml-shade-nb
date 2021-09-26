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

import com.shadowoflies.yaml.shade.nb.YamlSchemaDefinitionManager.SchemaLoadResult;
import java.beans.PropertyChangeEvent;
import java.beans.PropertyChangeListener;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.logging.Level;
import java.util.logging.Logger;
import org.openide.cookies.LineCookie;
import org.openide.filesystems.FileObject;
import org.openide.loaders.DataObject;
import org.openide.loaders.DataObjectNotFoundException;
import org.openide.text.Annotatable;
import org.openide.text.Line;

/**
 *
 * @author Gavin Boshoff
 */
public class YamlSchemaValidator {

    private static final Logger LOGGER = Logger.getLogger(YamlSchemaValidator.class.getName());

    private static final YamlSchemaValidator INSTANCE = new YamlSchemaValidator();

    static void handle(FileObject fileObject) {
        INSTANCE.validate(fileObject);
    }

    static List<YamlSchemaViolation> violations(DataObject dataObject) {
        return INSTANCE.getViolations(dataObject);
    }

    private final Map<DataObject, List<YamlSchemaViolation>> violationsMap;
    private final YamlSchemaViolationTranslator violationTranslator;
    private final YamlSchemaDefinitionManager schemaManager;

    private YamlSchemaValidator() {
        this.schemaManager = new YamlSchemaDefinitionManager();
        this.violationsMap = new HashMap<>();
        this.violationTranslator = new YamlSchemaViolationTranslator(this.schemaManager);
    }

    private List<YamlSchemaViolation> getViolations(DataObject dataObject) {
        return violationsMap.computeIfAbsent(dataObject, k -> new ArrayList());
    }

    private void clear(DataObject dataObject) {
        List<YamlSchemaViolation> daoViolations;

        daoViolations = getViolations(dataObject);
        daoViolations.forEach(violation -> violation.detach());
        daoViolations.clear();
    }

    private void validate(FileObject file) {
        DataObject dataObject;
        LineCookie lineCookie;

        try {
            dataObject = DataObject.find(file);
            lineCookie = dataObject.getLookup().lookup(LineCookie.class);

            clear(dataObject);

            if (lineCookie != null && checkSchema(dataObject, file, lineCookie)) {
                // Process the validation
                validateFile(dataObject, file, lineCookie);
            }
        } catch (DataObjectNotFoundException donfe) {
            LOGGER.log(Level.SEVERE, "Failed to retrieve data object for file: " + file, donfe);
        }
    }

    private boolean checkSchema(DataObject dataObject, FileObject file, LineCookie lineCookie) {
        SchemaLoadResult loadResult;

        loadResult = schemaManager.loadSchema(file);
        switch (loadResult) {
            case NO_SCHEMA:
                return false;
            case HTTP_ERROR:
                addViolation(dataObject, lineCookie, 0, "Could not retrieve schema");
                return false;
            case INVALID_URL:
                addViolation(dataObject, lineCookie, 0, "Schema URL is invalid");
                return false;
            case LOADED_CACHE:
            case LOADED_NEW:
                return true;
            case OTHER_ERROR:
            default:
                return false;
        }
    }

    private void validateFile(DataObject dataObject, FileObject file, LineCookie lineCookie) {
        List<YamlSchemaViolationTranslator.Violation> violations;

        violations = this.violationTranslator.translate(file);
        violations.forEach(violation ->
                addViolation(dataObject, lineCookie, violation.getLine(), violation.getMessage()));
    }

    private void addViolation(DataObject dataObject, LineCookie lineCookie, int line, String message) {
        YamlSchemaViolation violation;
        Line.Part currentPartLine;

        violation = new YamlSchemaViolation(line, message);
        getViolations(dataObject).add(violation);

        currentPartLine = lineCookie.getLineSet().getCurrent(line).createPart(0, 1);
        violation.attach(currentPartLine);

        currentPartLine.addPropertyChangeListener(new LineChangeListener(dataObject, currentPartLine, violation));
    }

    private void removeViolation(DataObject dataObject, YamlSchemaViolation violation) {
        getViolations(dataObject).remove(violation);
    }

    private class LineChangeListener implements PropertyChangeListener {

        private final YamlSchemaViolation violation;
        private final Line.Part currentLinePart;
        private final DataObject dataObject;

        private LineChangeListener(DataObject dataObject, Line.Part currentLinePart, YamlSchemaViolation violation) {
            this.currentLinePart = currentLinePart;
            this.dataObject = dataObject;
            this.violation = violation;
        }

        /**
         * Manage annotations on change event.
         *
         * @param evt current event
         */
        @Override
        public void propertyChange(PropertyChangeEvent evt) {
            if (Annotatable.PROP_TEXT.equals(evt.getPropertyName())
                    || evt.getPropertyName() == null) {

                this.currentLinePart.removePropertyChangeListener(this);
                this.violation.detach();
                removeViolation(this.dataObject, this.violation);
            }
        }
    }
}
