package br.com.lumenet.device;

import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;

public interface DeviceRepository extends JpaRepository<Device, UUID> {

    boolean existsByName(String name);
}
