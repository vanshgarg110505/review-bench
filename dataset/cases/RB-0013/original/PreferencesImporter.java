package com.acme.prefs;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;

public class PreferencesImporter {
    private final ObjectMapper mapper = new ObjectMapper();

    public Preferences load(byte[] payload) throws IOException {
        Preferences prefs = mapper.readValue(payload, Preferences.class);
        prefs.validate();
        return prefs;
    }
}
