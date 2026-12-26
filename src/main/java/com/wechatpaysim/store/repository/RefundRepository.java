package com.wechatpaysim.store.repository;

import com.wechatpaysim.domain.entity.Refund;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
@RequiredArgsConstructor
public class RefundRepository {

    private static final String COLUMNS = "id, project_id, mch_id, out_trade_no, transaction_id, out_refund_no, "
            + "refund_id, reason, notify_url, amount_refund, amount_total, amount_payer_total, amount_payer_refund, "
            + "currency, status, success_time, rule_snapshot, create_time, update_time";

    private static final RowMapper<Refund> ROW_MAPPER = (rs, rowNum) -> {
        Refund refund = new Refund();
        refund.setId(rs.getString("id"));
        refund.setProjectId(rs.getString("project_id"));
        refund.setMchId(rs.getString("mch_id"));
        refund.setOutTradeNo(rs.getString("out_trade_no"));
        refund.setTransactionId(rs.getString("transaction_id"));
        refund.setOutRefundNo(rs.getString("out_refund_no"));
        refund.setRefundId(rs.getString("refund_id"));
        refund.setReason(rs.getString("reason"));
        refund.setNotifyUrl(rs.getString("notify_url"));
        refund.setAmountRefund(rs.getInt("amount_refund"));
        refund.setAmountTotal(rs.getInt("amount_total"));
        refund.setAmountPayerTotal(rs.getInt("amount_payer_total"));
        refund.setAmountPayerRefund(rs.getInt("amount_payer_refund"));
        refund.setCurrency(rs.getString("currency"));
        refund.setStatus(rs.getString("status"));
        refund.setSuccessTime(rs.getString("success_time"));
        refund.setRuleSnapshot(rs.getString("rule_snapshot"));
        refund.setCreateTime(rs.getLong("create_time"));
        refund.setUpdateTime(rs.getLong("update_time"));
        return refund;
    };

    private final JdbcTemplate jdbcTemplate;

    public void insert(Refund refund) {
        jdbcTemplate.update("INSERT INTO refund (id, project_id, mch_id, out_trade_no, transaction_id, out_refund_no, "
                        + "refund_id, reason, notify_url, amount_refund, amount_total, amount_payer_total, "
                        + "amount_payer_refund, currency, status, success_time, rule_snapshot, create_time, update_time) "
                        + "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)",
                refund.getId(), refund.getProjectId(), refund.getMchId(), refund.getOutTradeNo(),
                refund.getTransactionId(), refund.getOutRefundNo(), refund.getRefundId(), refund.getReason(),
                refund.getNotifyUrl(), refund.getAmountRefund(), refund.getAmountTotal(), refund.getAmountPayerTotal(),
                refund.getAmountPayerRefund(), refund.getCurrency(), refund.getStatus(), refund.getSuccessTime(),
                refund.getRuleSnapshot(), refund.getCreateTime(), refund.getUpdateTime());
    }

    public Optional<Refund> findByMchIdAndOutRefundNo(String mchId, String outRefundNo) {
        List<Refund> list = jdbcTemplate.query(
                "SELECT " + COLUMNS + " FROM refund WHERE mch_id = ? AND out_refund_no = ?",
                ROW_MAPPER, mchId, outRefundNo);
        return list.stream().findFirst();
    }

    public Optional<Refund> findLatestByProjectAndOutRefundNo(String projectId, String outRefundNo) {
        List<Refund> list = jdbcTemplate.query(
                "SELECT " + COLUMNS + " FROM refund WHERE project_id = ? AND out_refund_no = ? "
                        + "ORDER BY create_time DESC LIMIT 1",
                ROW_MAPPER, projectId, outRefundNo);
        return list.stream().findFirst();
    }

    public List<Refund> findByProjectIdAndOutRefundNo(String projectId, String outRefundNo) {
        return jdbcTemplate.query(
                "SELECT " + COLUMNS + " FROM refund WHERE project_id = ? AND out_refund_no = ? ORDER BY create_time",
                ROW_MAPPER, projectId, outRefundNo);
    }

    public Optional<Refund> findByProjectIdAndMchIdAndOutRefundNo(String projectId, String mchId,
                                                                  String outRefundNo) {
        List<Refund> list = jdbcTemplate.query(
                "SELECT " + COLUMNS + " FROM refund WHERE project_id = ? AND mch_id = ? AND out_refund_no = ?",
                ROW_MAPPER, projectId, mchId, outRefundNo);
        return list.stream().findFirst();
    }

    public List<Refund> findByProjectId(String projectId) {
        return jdbcTemplate.query(
                "SELECT " + COLUMNS + " FROM refund WHERE project_id = ? ORDER BY create_time DESC",
                ROW_MAPPER, projectId);
    }

    public int sumOccupiedRefundAmount(String mchId, String outTradeNo) {
        Integer sum = jdbcTemplate.queryForObject(
                "SELECT COALESCE(SUM(amount_refund), 0) FROM refund WHERE mch_id = ? AND out_trade_no = ? "
                        + "AND status IN ('PROCESSING', 'SUCCESS', 'ABNORMAL')",
                Integer.class, mchId, outTradeNo);
        return sum == null ? 0 : sum;
    }

    public int finish(String id, String status, String successTime, long updateTime) {
        return jdbcTemplate.update("UPDATE refund SET status = ?, success_time = ?, update_time = ? "
                + "WHERE id = ? AND status = 'PROCESSING'", status, successTime, updateTime, id);
    }

    public void deleteByProjectId(String projectId) {
        jdbcTemplate.update("DELETE FROM refund WHERE project_id = ?", projectId);
    }
}
