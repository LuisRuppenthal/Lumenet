package br.com.lumenet.device;

import java.math.BigInteger;
import java.util.UUID;

import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.http.HttpStatus;
import org.hibernate.exception.ConstraintViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import static br.com.lumenet.device.TargetPolicyResponses.AuditResponse;
import static br.com.lumenet.device.TargetPolicyResponses.CidrResponse;
import static br.com.lumenet.device.TargetPolicyResponses.PagedAuditResponse;
import static br.com.lumenet.device.TargetPolicyResponses.PagedCidrResponse;

@Service
public class TargetPolicyService {

    private static final BigInteger MAX_ADDRESS_COUNT = BigInteger.valueOf(256);
    private static final int MAX_PAGE_SIZE = 1000;

    private final AllowedTargetCidrRepository allowedTargetCidrRepository;
    private final TargetPolicyAuditRepository targetPolicyAuditRepository;
    private final AllowedTargetPolicy allowedTargetPolicy;

    public TargetPolicyService(
            AllowedTargetCidrRepository allowedTargetCidrRepository,
            TargetPolicyAuditRepository targetPolicyAuditRepository,
            AllowedTargetPolicy allowedTargetPolicy
    ) {
        this.allowedTargetCidrRepository = allowedTargetCidrRepository;
        this.targetPolicyAuditRepository = targetPolicyAuditRepository;
        this.allowedTargetPolicy = allowedTargetPolicy;
    }

    @Transactional(readOnly = true)
    public PagedCidrResponse listCidrs(int page, int size) {
        validatePagination(page, size);
        Page<AllowedTargetCidr> results = allowedTargetCidrRepository.findAll(
                PageRequest.of(page, size, Sort.by(Sort.Direction.ASC, "cidr"))
        );
        return new PagedCidrResponse(
                results.getContent().stream().map(this::toCidrResponse).toList(),
                results.getTotalElements(),
                results.hasNext() ? results.getNumber() + 1 : null
        );
    }

    @Transactional(readOnly = true)
    public PagedAuditResponse listAudit(int page, int size) {
        validatePagination(page, size);
        Sort sort = Sort.by(Sort.Direction.DESC, "changedAtUtc")
                .and(Sort.by(Sort.Direction.DESC, "id"));
        Page<TargetPolicyAudit> results = targetPolicyAuditRepository.findAll(
                PageRequest.of(page, size, sort)
        );
        return new PagedAuditResponse(
                results.getContent().stream().map(this::toAuditResponse).toList(),
                results.getTotalElements(),
                results.hasNext() ? results.getNumber() + 1 : null
        );
    }

    @Transactional
    public CidrResponse addCidr(String value, String actor) {
        CidrRange cidr = CidrRange.parseLiteral(value);
        if (cidr == null) {
            throw new TargetPolicyException(
                    HttpStatus.BAD_REQUEST,
                    "O CIDR deve conter um endereço IPv4 ou IPv6 literal válido"
            );
        }

        BigInteger addressCount = cidr.addressCount();
        if (addressCount.compareTo(MAX_ADDRESS_COUNT) > 0) {
            throw new TargetPolicyException(
                    HttpStatus.BAD_REQUEST,
                    "O CIDR não pode conter mais de 256 endereços"
            );
        }

        for (int index = 0; index < addressCount.intValue(); index++) {
            if (allowedTargetPolicy.isBlockedByRn02(cidr.addressAt(index))) {
                throw new TargetPolicyException(
                        HttpStatus.BAD_REQUEST,
                        "O CIDR inclui endereços bloqueados pela política de segurança"
                );
            }
        }

        String normalizedCidr = cidr.normalizedCidr();
        if (allowedTargetCidrRepository.existsByCidr(normalizedCidr)) {
            throw new TargetPolicyException(
                    HttpStatus.CONFLICT,
                    "O CIDR já está cadastrado"
            );
        }

        AllowedTargetCidr allowedTargetCidr =
                new AllowedTargetCidr(normalizedCidr, actor);
        try {
            allowedTargetCidr = allowedTargetCidrRepository.saveAndFlush(allowedTargetCidr);
        } catch (DataIntegrityViolationException exception) {
            if (!isDuplicateCidrViolation(exception)) {
                throw exception;
            }
            throw new TargetPolicyException(
                    HttpStatus.CONFLICT,
                    "O CIDR já está cadastrado"
            );
        }
        targetPolicyAuditRepository.save(new TargetPolicyAudit(
                normalizedCidr,
                TargetPolicyAuditAction.ADD,
                actor
        ));
        return toCidrResponse(allowedTargetCidr);
    }

    @Transactional
    public void removeCidr(UUID id, String actor) {
        AllowedTargetCidr cidr = allowedTargetCidrRepository.findByIdForUpdate(id)
                .orElseThrow(() -> new TargetPolicyException(
                        HttpStatus.NOT_FOUND,
                        "O CIDR não foi encontrado"
                ));
        if (allowedTargetCidrRepository.hasActiveScan()) {
            throw new TargetPolicyException(HttpStatus.CONFLICT,
                    "Não é possível remover CIDR enquanto houver busca reservada");
        }
        allowedTargetCidrRepository.delete(cidr);
        targetPolicyAuditRepository.save(new TargetPolicyAudit(
                cidr.getCidr(),
                TargetPolicyAuditAction.REMOVE,
                actor
        ));
    }

    private boolean isDuplicateCidrViolation(DataIntegrityViolationException exception) {
        Throwable cause = exception;
        while (cause != null) {
            if (cause instanceof ConstraintViolationException violation) {
                return "uk_allowed_target_cidr_cidr".equals(violation.getConstraintName());
            }
            cause = cause.getCause();
        }
        return false;
    }

    private void validatePagination(int page, int size) {
        if (page < 0) {
            throw new TargetPolicyException(
                    HttpStatus.BAD_REQUEST,
                    "A página deve ser maior ou igual a zero"
            );
        }
        if (size < 1 || size > MAX_PAGE_SIZE) {
            throw new TargetPolicyException(
                    HttpStatus.BAD_REQUEST,
                    "O tamanho da página deve estar entre 1 e " + MAX_PAGE_SIZE
            );
        }
    }

    private CidrResponse toCidrResponse(AllowedTargetCidr cidr) {
        return new CidrResponse(
                cidr.getId(),
                cidr.getCidr(),
                cidr.getCreatedAtUtc(),
                cidr.getCreatedBy()
        );
    }

    private AuditResponse toAuditResponse(TargetPolicyAudit audit) {
        return new AuditResponse(
                audit.getId(),
                audit.getCidr(),
                audit.getAction(),
                audit.getActor(),
                audit.getChangedAtUtc()
        );
    }
}
