package com.wechatpaysim.protocol.controller;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.wechatpaysim.domain.dto.PrepayCommand;
import com.wechatpaysim.domain.dto.RefundCommand;
import com.wechatpaysim.domain.entity.Merchant;
import com.wechatpaysim.domain.entity.PayTransaction;
import com.wechatpaysim.domain.entity.Refund;
import com.wechatpaysim.domain.service.OrderService;
import com.wechatpaysim.domain.service.RefundService;
import com.wechatpaysim.protocol.dto.CloseRequest;
import com.wechatpaysim.protocol.dto.PrepayRequest;
import com.wechatpaysim.protocol.dto.RefundRequest;
import com.wechatpaysim.protocol.exception.ProtocolException;
import com.wechatpaysim.protocol.filter.ProtocolAuthFilter;
import com.wechatpaysim.protocol.support.ProtocolResponder;
import com.wechatpaysim.protocol.support.WechatPayloadBuilder;
import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

@RestController
@RequestMapping("/v3")
@RequiredArgsConstructor
public class ProtocolController {

    private final OrderService orderService;
    private final RefundService refundService;
    private final ProtocolResponder responder;
    private final ObjectMapper objectMapper;

    @PostMapping("/pay/transactions/jsapi")
    public ResponseEntity<byte[]> jsapiPrepay(HttpServletRequest request) {
        return prepay(request, "JSAPI");
    }

    @PostMapping("/pay/transactions/app")
    public ResponseEntity<byte[]> appPrepay(HttpServletRequest request) {
        return prepay(request, "APP");
    }

    private ResponseEntity<byte[]> prepay(HttpServletRequest request, String tradeType) {
        Merchant merchant = merchant(request);
        PrepayRequest body = readBody(request, PrepayRequest.class);
        PrepayRequest.Amount amount = body.getAmount();
        PrepayRequest.Payer payer = body.getPayer();
        PrepayCommand command = new PrepayCommand(
                tradeType,
                body.getAppid(),
                body.getMchid(),
                body.getDescription(),
                body.getOutTradeNo(),
                body.getTimeExpire(),
                body.getAttach(),
                body.getNotifyUrl(),
                amount == null ? null : amount.getTotal(),
                amount == null ? null : amount.getCurrency(),
                payer == null ? null : payer.getOpenid());
        String prepayId = orderService.prepay(merchant, command);
        return responder.ok(merchant, Map.of("prepay_id", prepayId));
    }

    @GetMapping("/pay/transactions/out-trade-no/{outTradeNo}")
    public ResponseEntity<byte[]> queryByOutTradeNo(HttpServletRequest request,
                                                   @PathVariable("outTradeNo") String outTradeNo,
                                                   @RequestParam(value = "mchid", required = false) String mchid) {
        Merchant merchant = merchant(request);
        requireMchid(merchant, mchid);
        PayTransaction tx = orderService.queryByOutTradeNo(merchant, outTradeNo);
        return responder.ok(merchant, WechatPayloadBuilder.transactionResponse(tx));
    }

    @GetMapping("/pay/transactions/id/{transactionId}")
    public ResponseEntity<byte[]> queryByTransactionId(HttpServletRequest request,
                                                      @PathVariable("transactionId") String transactionId,
                                                      @RequestParam(value = "mchid", required = false) String mchid) {
        Merchant merchant = merchant(request);
        requireMchid(merchant, mchid);
        PayTransaction tx = orderService.queryByTransactionId(merchant, transactionId);
        return responder.ok(merchant, WechatPayloadBuilder.transactionResponse(tx));
    }

    @PostMapping("/pay/transactions/out-trade-no/{outTradeNo}/close")
    public ResponseEntity<byte[]> close(HttpServletRequest request,
                                        @PathVariable("outTradeNo") String outTradeNo) {
        Merchant merchant = merchant(request);
        CloseRequest body = readBody(request, CloseRequest.class);
        if (body.getMchid() == null || body.getMchid().isBlank()) {
            throw new ProtocolException(400, "PARAM_ERROR", "mchid 不能为空");
        }
        orderService.closeByProtocol(merchant, outTradeNo, body.getMchid());
        return responder.noContent(merchant);
    }

    @PostMapping("/refund/domestic/refunds")
    public ResponseEntity<byte[]> createRefund(HttpServletRequest request) {
        Merchant merchant = merchant(request);
        RefundRequest body = readBody(request, RefundRequest.class);
        RefundRequest.Amount amount = body.getAmount();
        RefundCommand command = new RefundCommand(
                merchant.getMchId(),
                body.getOutTradeNo(),
                body.getTransactionId(),
                body.getOutRefundNo(),
                body.getReason(),
                body.getNotifyUrl(),
                amount == null ? null : amount.getRefund(),
                amount == null ? null : amount.getTotal(),
                amount == null ? null : amount.getCurrency());
        Refund refund = refundService.createRefund(merchant, command);
        return responder.ok(merchant, WechatPayloadBuilder.refundResponse(refund));
    }

    @GetMapping("/refund/domestic/refunds/{outRefundNo}")
    public ResponseEntity<byte[]> queryRefund(HttpServletRequest request,
                                             @PathVariable("outRefundNo") String outRefundNo) {
        Merchant merchant = merchant(request);
        Refund refund = refundService.queryByOutRefundNo(merchant, outRefundNo);
        return responder.ok(merchant, WechatPayloadBuilder.refundResponse(refund));
    }

    private Merchant merchant(HttpServletRequest request) {
        return (Merchant) request.getAttribute(ProtocolAuthFilter.ATTR_MERCHANT);
    }

    private void requireMchid(Merchant merchant, String mchid) {
        if (mchid == null || mchid.isBlank()) {
            throw new ProtocolException(400, "PARAM_ERROR", "缺少查询参数 mchid");
        }
        if (!merchant.getMchId().equals(mchid)) {
            throw new ProtocolException(400, "PARAM_ERROR", "mchid 与请求签名商户号不一致");
        }
    }

    private <T> T readBody(HttpServletRequest request, Class<T> type) {
        byte[] body = (byte[]) request.getAttribute(ProtocolAuthFilter.ATTR_BODY);
        if (body == null || body.length == 0) {
            throw new ProtocolException(400, "PARAM_ERROR", "请求体不能为空");
        }
        try {
            return objectMapper.readValue(body, type);
        } catch (java.io.IOException e) {
            throw new ProtocolException(400, "PARAM_ERROR", "请求体 JSON 格式错误");
        }
    }
}
