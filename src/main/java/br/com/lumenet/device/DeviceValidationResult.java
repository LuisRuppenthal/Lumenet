package br.com.lumenet.device;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public final class DeviceValidationResult {

    private final Map<String, List<String>> fieldErrors;

    public DeviceValidationResult(Map<String, List<String>> fieldErrors) {
        Map<String, List<String>> copiedErrors = new LinkedHashMap<>();
        fieldErrors.forEach((field, messages) ->
                copiedErrors.put(field, Collections.unmodifiableList(new ArrayList<>(messages))));
        this.fieldErrors = Collections.unmodifiableMap(copiedErrors);
    }

    public boolean isValid() {
        return fieldErrors.isEmpty();
    }

    public List<String> getInvalidFields() {
        return List.copyOf(fieldErrors.keySet());
    }

    public Map<String, List<String>> getFieldErrors() {
        return fieldErrors;
    }
}
