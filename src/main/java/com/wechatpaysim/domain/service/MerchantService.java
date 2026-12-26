package com.wechatpaysim.domain.service;

import com.wechatpaysim.domain.entity.Merchant;

import java.util.List;
import java.util.Optional;

public interface MerchantService {

    Merchant registerMerchant(String projectId, String appId, String mchId);

    List<Merchant> listByProject(String projectId);

    Optional<Merchant> findByMchId(String mchId);

    Merchant requireMerchantInProject(String projectId, String mchId);

    void insertDemoMerchant(Merchant merchant);
}
