package br.com.lumenet.device;

import com.fasterxml.jackson.databind.annotation.JsonDeserialize;
import com.fasterxml.jackson.annotation.JsonIgnore;

public record LatencyThresholds(
        @JsonDeserialize(using = StrictIntegerDeserializer.class) Integer darkGreen,
        @JsonDeserialize(using = StrictIntegerDeserializer.class) Integer green,
        @JsonDeserialize(using = StrictIntegerDeserializer.class) Integer yellow,
        @JsonDeserialize(using = StrictIntegerDeserializer.class) Integer orange
) {
    @JsonIgnore
    public boolean isValid() {
        return darkGreen != null && green != null && yellow != null && orange != null
                && darkGreen > 0 && darkGreen < green && green < yellow && yellow < orange;
    }
}
