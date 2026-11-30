package br.com.lumenet.check;

import br.com.lumenet.device.Device;

public interface Checker {
    TcpCheckOutcome check(Device device);
}
