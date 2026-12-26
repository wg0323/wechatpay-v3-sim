package com.wechatpaysim.domain.service;

import com.wechatpaysim.domain.dto.PrepayCommand;
import com.wechatpaysim.domain.entity.Merchant;
import com.wechatpaysim.domain.entity.PayTransaction;

import java.util.List;

public interface OrderService {

    String prepay(Merchant merchant, PrepayCommand command);

    PayTransaction queryByOutTradeNo(Merchant merchant, String outTradeNo);

    PayTransaction queryByTransactionId(Merchant merchant, String transactionId);

    void closeByProtocol(Merchant merchant, String outTradeNo, String bodyMchId);

    List<PayTransaction> listByProject(String projectId);

    PayTransaction getProjectOrder(String projectId, String outTradeNo, String mchId);

    PayTransaction manualPay(String projectId, String outTradeNo, String mchId);

    PayTransaction manualClose(String projectId, String outTradeNo, String mchId);

    PayTransaction manualFail(String projectId, String outTradeNo, String mchId);

    void processDueActions();
}
