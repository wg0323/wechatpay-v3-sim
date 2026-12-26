package com.wechatpaysim.domain.service.impl;

import com.wechatpaysim.crypto.RsaUtils;
import com.wechatpaysim.domain.entity.Merchant;
import com.wechatpaysim.domain.service.MerchantService;
import com.wechatpaysim.exception.ApiException;
import com.wechatpaysim.store.repository.MerchantRepository;
import com.wechatpaysim.util.HashUtils;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.security.KeyPair;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.regex.Pattern;

@Slf4j
@Service
@RequiredArgsConstructor
public class MerchantServiceImpl implements MerchantService {

    private static final Pattern MCH_ID_PATTERN = Pattern.compile("[A-Za-z0-9]{6,32}");
    private static final Pattern APP_ID_PATTERN = Pattern.compile("[A-Za-z0-9_-]{4,64}");

    private final MerchantRepository merchantRepository;

    @Override
    public synchronized Merchant registerMerchant(String projectId, String appId, String mchId) {
        if (appId == null || !APP_ID_PATTERN.matcher(appId).matches()) {
            throw new ApiException(400, "INVALID_APP_ID", "appId 格式非法");
        }
        if (mchId == null || !MCH_ID_PATTERN.matcher(mchId).matches()) {
            throw new ApiException(400, "INVALID_MCH_ID", "mchId 格式非法");
        }
        if (merchantRepository.existsByMchId(mchId)) {
            throw new ApiException(409, "MCH_ID_EXISTS", "商户号已登记: " + mchId);
        }
        long now = System.currentTimeMillis();
        Merchant merchant = new Merchant();
        merchant.setId(HashUtils.randomHex(16));
        merchant.setProjectId(projectId);
        merchant.setAppId(appId);
        merchant.setMchId(mchId);
        merchant.setMerchantSerialNo(generateSerialNo());
        KeyPair merchantKeyPair = RsaUtils.generateKeyPair();
        merchant.setMerchantPrivateKey(RsaUtils.toPrivatePem(merchantKeyPair.getPrivate()));
        merchant.setMerchantPublicKey(RsaUtils.toPublicPem(merchantKeyPair.getPublic()));
        KeyPair platformKeyPair = RsaUtils.generateKeyPair();
        merchant.setPlatformPrivateKey(RsaUtils.toPrivatePem(platformKeyPair.getPrivate()));
        merchant.setPlatformPublicKey(RsaUtils.toPublicPem(platformKeyPair.getPublic()));
        merchant.setPlatformPublicKeyId("PUB_KEY_ID_" + HashUtils.randomDigits(32));
        merchant.setApiV3Key(HashUtils.randomAlphanumeric(32));
        merchant.setCreateTime(now);
        merchant.setUpdateTime(now);
        merchantRepository.insert(merchant);
        log.info("登记商户 projectId={} mchId={}", projectId, mchId);
        return merchant;
    }

    @Override
    public List<Merchant> listByProject(String projectId) {
        return merchantRepository.findByProjectId(projectId);
    }

    @Override
    public Optional<Merchant> findByMchId(String mchId) {
        return merchantRepository.findByMchId(mchId);
    }

    @Override
    public Merchant requireMerchantInProject(String projectId, String mchId) {
        Merchant merchant = merchantRepository.findByMchId(mchId)
                .orElseThrow(() -> new ApiException(404, "MERCHANT_NOT_FOUND", "商户不存在: " + mchId));
        if (!merchant.getProjectId().equals(projectId)) {
            throw new ApiException(404, "MERCHANT_NOT_FOUND", "商户不存在: " + mchId);
        }
        return merchant;
    }

    @Override
    public void insertDemoMerchant(Merchant merchant) {
        merchantRepository.insert(merchant);
    }

    private String generateSerialNo() {
        return UUID.randomUUID().toString().replace("-", "").toUpperCase()
                + UUID.randomUUID().toString().replace("-", "").toUpperCase().substring(0, 8);
    }
}
