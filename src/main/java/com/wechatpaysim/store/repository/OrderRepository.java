package com.wechatpaysim.store.repository;

import com.wechatpaysim.domain.entity.PayTransaction;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
@RequiredArgsConstructor
public class OrderRepository {

    private static final String COLUMNS = "id, project_id, mch_id, app_id, out_trade_no, transaction_id, trade_type, "
            + "description, attach, notify_url, amount_total, payer_total, currency, payer_openid, trade_state, "
            + "prepay_id, success_time, rule_snapshot, auto_pay_due_at, close_due_at, create_time, update_time";

    private static final RowMapper<PayTransaction> ROW_MAPPER = (rs, rowNum) -> {
        PayTransaction tx = new PayTransaction();
        tx.setId(rs.getString("id"));
        tx.setProjectId(rs.getString("project_id"));
        tx.setMchId(rs.getString("mch_id"));
        tx.setAppId(rs.getString("app_id"));
        tx.setOutTradeNo(rs.getString("out_trade_no"));
        tx.setTransactionId(rs.getString("transaction_id"));
        tx.setTradeType(rs.getString("trade_type"));
        tx.setDescription(rs.getString("description"));
        tx.setAttach(rs.getString("attach"));
        tx.setNotifyUrl(rs.getString("notify_url"));
        tx.setAmountTotal(rs.getInt("amount_total"));
        int payerTotal = rs.getInt("payer_total");
        tx.setPayerTotal(rs.wasNull() ? null : payerTotal);
        tx.setCurrency(rs.getString("currency"));
        tx.setPayerOpenid(rs.getString("payer_openid"));
        tx.setTradeState(rs.getString("trade_state"));
        tx.setPrepayId(rs.getString("prepay_id"));
        tx.setSuccessTime(rs.getString("success_time"));
        tx.setRuleSnapshot(rs.getString("rule_snapshot"));
        long autoPayDueAt = rs.getLong("auto_pay_due_at");
        tx.setAutoPayDueAt(rs.wasNull() ? null : autoPayDueAt);
        long closeDueAt = rs.getLong("close_due_at");
        tx.setCloseDueAt(rs.wasNull() ? null : closeDueAt);
        tx.setCreateTime(rs.getLong("create_time"));
        tx.setUpdateTime(rs.getLong("update_time"));
        return tx;
    };

    private final JdbcTemplate jdbcTemplate;

    public void insert(PayTransaction tx) {
        jdbcTemplate.update("INSERT INTO pay_transaction (id, project_id, mch_id, app_id, out_trade_no, "
                        + "transaction_id, trade_type, description, attach, notify_url, amount_total, payer_total, "
                        + "currency, payer_openid, trade_state, prepay_id, success_time, rule_snapshot, "
                        + "auto_pay_due_at, close_due_at, create_time, update_time) "
                        + "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)",
                tx.getId(), tx.getProjectId(), tx.getMchId(), tx.getAppId(), tx.getOutTradeNo(),
                tx.getTransactionId(), tx.getTradeType(), tx.getDescription(), tx.getAttach(), tx.getNotifyUrl(),
                tx.getAmountTotal(), tx.getPayerTotal(), tx.getCurrency(), tx.getPayerOpenid(), tx.getTradeState(),
                tx.getPrepayId(), tx.getSuccessTime(), tx.getRuleSnapshot(), tx.getAutoPayDueAt(),
                tx.getCloseDueAt(), tx.getCreateTime(), tx.getUpdateTime());
    }

    public Optional<PayTransaction> findByMchIdAndOutTradeNo(String mchId, String outTradeNo) {
        List<PayTransaction> list = jdbcTemplate.query(
                "SELECT " + COLUMNS + " FROM pay_transaction WHERE mch_id = ? AND out_trade_no = ?",
                ROW_MAPPER, mchId, outTradeNo);
        return list.stream().findFirst();
    }

    public Optional<PayTransaction> findByMchIdAndTransactionId(String mchId, String transactionId) {
        List<PayTransaction> list = jdbcTemplate.query(
                "SELECT " + COLUMNS + " FROM pay_transaction WHERE mch_id = ? AND transaction_id = ?",
                ROW_MAPPER, mchId, transactionId);
        return list.stream().findFirst();
    }

    public Optional<PayTransaction> findLatestByProjectAndOutTradeNo(String projectId, String outTradeNo) {
        List<PayTransaction> list = jdbcTemplate.query(
                "SELECT " + COLUMNS + " FROM pay_transaction WHERE project_id = ? AND out_trade_no = ? "
                        + "ORDER BY create_time DESC LIMIT 1",
                ROW_MAPPER, projectId, outTradeNo);
        return list.stream().findFirst();
    }

    public List<PayTransaction> findByProjectIdAndOutTradeNo(String projectId, String outTradeNo) {
        return jdbcTemplate.query(
                "SELECT " + COLUMNS + " FROM pay_transaction WHERE project_id = ? AND out_trade_no = ? "
                        + "ORDER BY create_time",
                ROW_MAPPER, projectId, outTradeNo);
    }

    public Optional<PayTransaction> findByProjectIdAndMchIdAndOutTradeNo(String projectId, String mchId,
                                                                        String outTradeNo) {
        List<PayTransaction> list = jdbcTemplate.query(
                "SELECT " + COLUMNS + " FROM pay_transaction "
                        + "WHERE project_id = ? AND mch_id = ? AND out_trade_no = ?",
                ROW_MAPPER, projectId, mchId, outTradeNo);
        return list.stream().findFirst();
    }

    public List<PayTransaction> findByProjectId(String projectId) {
        return jdbcTemplate.query(
                "SELECT " + COLUMNS + " FROM pay_transaction WHERE project_id = ? ORDER BY create_time DESC",
                ROW_MAPPER, projectId);
    }

    public int markPaid(String id, String transactionId, String successTime, int payerTotal, long updateTime) {
        return jdbcTemplate.update("UPDATE pay_transaction SET trade_state = 'SUCCESS', transaction_id = ?, "
                        + "success_time = ?, payer_total = ?, auto_pay_due_at = NULL, close_due_at = NULL, "
                        + "update_time = ? WHERE id = ? AND trade_state = 'NOTPAY'",
                transactionId, successTime, payerTotal, updateTime, id);
    }

    public int markClosed(String id, long updateTime) {
        return jdbcTemplate.update("UPDATE pay_transaction SET trade_state = 'CLOSED', auto_pay_due_at = NULL, "
                        + "close_due_at = NULL, update_time = ? WHERE id = ? AND trade_state = 'NOTPAY'",
                updateTime, id);
    }

    public List<PayTransaction> findDueAutoPay(long now) {
        return jdbcTemplate.query("SELECT " + COLUMNS + " FROM pay_transaction "
                        + "WHERE trade_state = 'NOTPAY' AND auto_pay_due_at IS NOT NULL AND auto_pay_due_at <= ? "
                        + "ORDER BY auto_pay_due_at",
                ROW_MAPPER, now);
    }

    public List<PayTransaction> findDueClose(long now) {
        return jdbcTemplate.query("SELECT " + COLUMNS + " FROM pay_transaction "
                        + "WHERE trade_state = 'NOTPAY' AND close_due_at IS NOT NULL AND close_due_at <= ? "
                        + "ORDER BY close_due_at",
                ROW_MAPPER, now);
    }

    public void deleteByProjectId(String projectId) {
        jdbcTemplate.update("DELETE FROM pay_transaction WHERE project_id = ?", projectId);
    }
}
