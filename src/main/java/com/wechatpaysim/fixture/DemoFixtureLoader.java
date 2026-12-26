package com.wechatpaysim.fixture;

import com.wechatpaysim.config.SimProperties;
import com.wechatpaysim.domain.entity.Merchant;
import com.wechatpaysim.domain.entity.Project;
import com.wechatpaysim.domain.service.MerchantService;
import com.wechatpaysim.store.repository.MerchantRepository;
import com.wechatpaysim.store.repository.ProjectRepository;
import com.wechatpaysim.util.HashUtils;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Optional;

/**
 * 启动时加载 fixtures/dev 中固定的 demo 项目与商户密钥材料。
 */
@Slf4j
@Component
@Order(0)
@RequiredArgsConstructor
public class DemoFixtureLoader implements ApplicationRunner {

    private final SimProperties properties;
    private final ProjectRepository projectRepository;
    private final MerchantRepository merchantRepository;
    private final MerchantService merchantService;

    @Override
    public void run(ApplicationArguments args) {
        SimProperties.DemoMerchant demo = properties.getDemoMerchant();
        long now = System.currentTimeMillis();
        Optional<Project> existingProject = projectRepository.findByKey(demo.getProjectKey());
        Project project;
        if (existingProject.isPresent()) {
            project = existingProject.get();
        } else {
            project = new Project();
            project.setId(HashUtils.randomHex(16));
            project.setProjectKey(demo.getProjectKey());
            project.setProjectTokenHash(HashUtils.sha256Hex(demo.getProjectToken()));
            project.setCreateTime(now);
            project.setUpdateTime(now);
            projectRepository.insert(project);
            log.info("初始化 demo 项目 projectKey={}", demo.getProjectKey());
        }
        if (merchantRepository.findByMchId(demo.getMchId()).isPresent()) {
            return;
        }
        Path dir = Paths.get(properties.getDemoFixtureDir());
        Merchant merchant = new Merchant();
        merchant.setId(HashUtils.randomHex(16));
        merchant.setProjectId(project.getId());
        merchant.setAppId(demo.getAppId());
        merchant.setMchId(demo.getMchId());
        merchant.setMerchantSerialNo(demo.getMerchantSerialNo());
        merchant.setApiV3Key(demo.getApiV3Key());
        merchant.setPlatformPublicKeyId(demo.getPubKeyId());
        merchant.setMerchantPrivateKey(readPem(dir.resolve("merchant_private_key.pem")));
        merchant.setMerchantPublicKey(readPem(dir.resolve("merchant_public_key.pem")));
        merchant.setPlatformPrivateKey(readPem(dir.resolve("platform_private_key.pem")));
        merchant.setPlatformPublicKey(readPem(dir.resolve("wechatpay_public_key.pem")));
        merchant.setCreateTime(now);
        merchant.setUpdateTime(now);
        merchantService.insertDemoMerchant(merchant);
        log.info("初始化 demo 商户 fixtureDir={} mchId={}", dir.toAbsolutePath(), demo.getMchId());
    }

    private String readPem(Path path) {
        try {
            return Files.readString(path, StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new IllegalStateException("读取 demo fixture 密钥失败: " + path.toAbsolutePath(), e);
        }
    }
}
