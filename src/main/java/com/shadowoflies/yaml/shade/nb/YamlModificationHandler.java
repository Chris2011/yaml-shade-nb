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

import java.beans.PropertyChangeEvent;
import java.beans.PropertyChangeListener;
import java.util.HashSet;
import org.openide.filesystems.FileChangeAdapter;
import org.openide.filesystems.FileEvent;
import org.openide.filesystems.FileObject;
import org.openide.loaders.DataObject;
import org.openide.windows.OnShowing;
import org.openide.windows.TopComponent;
import org.openide.windows.WindowManager;

/**
 *
 * @author Gavin Boshoff
 */
@OnShowing
public class YamlModificationHandler implements Runnable {

    private static final String FILE_OPENED = "opened";

    private static final FileChangeHandler CHANGE_HANDLER;

    static {
        CHANGE_HANDLER = new FileChangeHandler();
    }

    public YamlModificationHandler() {}

    @Override
    public void run() {
        this.registerListener();
    }

    private void registerListener() {
        WindowManager.getDefault().getRegistry()
                .addPropertyChangeListener(new YamlModificationHandler.Listener());
    }

    static class Listener implements PropertyChangeListener {

        private Listener() {}

        @Override
        public void propertyChange(PropertyChangeEvent evt) {
            if (evt.getPropertyName().equals(FILE_OPENED)) {
                HashSet<TopComponent> components;

                components = ((HashSet<TopComponent>) evt.getNewValue());
                components.stream()
                        .map(comp -> comp.getLookup().lookup(DataObject.class))
                        .filter(dao -> dao != null)
                        .map(dao -> dao.getPrimaryFile())
                        .filter(file -> file != null && CommonUtil.isYamlFile(file))
                        .forEach(file -> {
                            YamlSchemaValidator.handle(file);

                            file.addFileChangeListener(CHANGE_HANDLER);
                        });
            }
        }
    }

    // Stateless
    private static class FileChangeHandler extends FileChangeAdapter {

        private volatile FileObject previousFo;
        private volatile long previousTime;

        private FileChangeHandler() {
            this.previousTime = Long.MIN_VALUE;
        }

        @Override
        public void fileChanged(FileEvent fe) {
            boolean execHandle = true;

            // The IDE triggers this event from multiple sources
            // We try and reduce repeated executions
            if (fe.getTime() - previousTime  < 2L && previousFo == fe.getFile()) {
                execHandle = false;
            }

            previousTime = fe.getTime();
            previousFo = fe.getFile();

            if (execHandle) {
                YamlSchemaValidator.handle(fe.getFile());
            }
        }
    }
}
