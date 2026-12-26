package com.wechatpaysim.domain.service;

import com.wechatpaysim.domain.dto.RefundCommand;
import com.wechatpaysim.domain.entity.Merchant;
import com.wechatpaysim.domain.entity.Refund;

import java.util.List;

public interface RefundService {

    Refund createRefund(Merchant merchant, RefundCommand command);

    Refund queryByOutRefundNo(Merchant merchant, String outRefundNo);

    List<Refund> listByProject(String projectId);

    Refund finish(String projectId, String outRefundNo, String status, String mchId);
}
