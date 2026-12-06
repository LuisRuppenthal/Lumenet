package br.com.lumenet.device;

import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;

public interface AllowedTargetCidrRepository extends JpaRepository<AllowedTargetCidr, UUID> {

    boolean existsByCidr(String cidr);
}
