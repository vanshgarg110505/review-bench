package com.acme.prefs;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.ObjectInputStream;

public class PreferencesImporter {
    public Preferences load(byte[] payload) throws IOException, ClassNotFoundException {
        try (ObjectInputStream in = new ObjectInputStream(new ByteArrayInputStream(payload))) {
            Preferences prefs = (Preferences) in.readObject();
            prefs.validate();
            return prefs;
        }
    }
}
