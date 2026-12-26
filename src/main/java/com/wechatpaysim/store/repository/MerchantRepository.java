package com.wechatpaysim.store.repository;

import com.wechatpaysim.domain.entity.Merchant;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
@RequiredArgsConstructor
public class MerchantRepository {

    private static final String COLUMNS = "id, project_id, app_id, mch_id, merchant_serial_no, merchant_private_key, "
            + "merchant_public_key, api_v3_key, platform_public_key_id, platform_private_key, platform_public_key, "
            + "create_time, update_time";

    private static final RowMapper<Merchant> ROW_MAPPER = (rs, rowNum) -> {
        Merchant merchant = new Merchant();
        merchant.setId(rs.getString("id"));
        merchant.setProjectId(rs.getString("project_id"));
        merchant.setAppId(rs.getString("app_id"));
        merchant.setMchId(rs.getString("mch_id"));
        merchant.setMerchantSerialNo(rs.getString("merchant_serial_no"));
        merchant.setMerchantPrivateKey(rs.getString("merchant_private_key"));
        merchant.setMerchantPublicKey(rs.getString("merchant_public_key"));
        merchant.setApiV3Key(rs.getString("api_v3_key"));
        merchant.setPlatformPublicKeyId(rs.getString("platform_public_key_id"));
        merchant.setPlatformPrivateKey(rs.getString("platform_private_key"));
        merchant.setPlatformPublicKey(rs.getString("platform_public_key"));
        merchant.setCreateTime(rs.getLong("create_time"));
        merchant.setUpdateTime(rs.getLong("update_time"));
        return merchant;
    };

    private final JdbcTemplate jdbcTemplate;

    public void insert(Merchant merchant) {
        jdbcTemplate.update("INSERT INTO merchant (id, project_id, app_id, mch_id, merchant_serial_no, "
                        + "merchant_private_key, merchant_public_key, api_v3_key, platform_public_key_id, "
                        + "platform_private_key, platform_public_key, create_time, update_time) "
                        + "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)",
                merchant.getId(), merchant.getProjectId(), merchant.getAppId(), merchant.getMchId(),
                merchant.getMerchantSerialNo(), merchant.getMerchantPrivateKey(), merchant.getMerchantPublicKey(),
                merchant.getApiV3Key(), merchant.getPlatformPublicKeyId(), merchant.getPlatformPrivateKey(),
                merchant.getPlatformPublicKey(), merchant.getCreateTime(), merchant.getUpdateTime());
    }

    public Optional<Merchant> findByMchId(String mchId) {
        List<Merchant> list = jdbcTemplate.query(
                "SELECT " + COLUMNS + " FROM merchant WHERE mch_id = ?", ROW_MAPPER, mchId);
        return list.stream().findFirst();
    }

    public List<Merchant> findByProjectId(String projectId) {
        return jdbcTemplate.query(
                "SELECT " + COLUMNS + " FROM merchant WHERE project_id = ? ORDER BY create_time",
                ROW_MAPPER, projectId);
    }

    public boolean existsByMchId(String mchId) {
        Integer count = jdbcTemplate.queryForObject(
                "SELECT count(*) FROM merchant WHERE mch_id = ?", Integer.class, mchId);
        return count != null && count > 0;
    }
}
