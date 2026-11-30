package br.com.lumenet.device;

import java.util.List;

public record PagedDeviceResponse(
        List<DeviceResponse> items,
        long total,
        Integer nextPage
) {
}
