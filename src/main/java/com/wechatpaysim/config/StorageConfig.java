package com.wechatpaysim.config;

import com.zaxxer.hikari.HikariConfig;
import com.zaxxer.hikari.HikariDataSource;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.sqlite.SQLiteConfig;
import org.sqlite.SQLiteDataSource;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import javax.sql.DataSource;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;

@Slf4j
@Configuration
@RequiredArgsConstructor
public class StorageConfig {

    private final SimProperties properties;

    @Bean
    public DataSource dataSource() throws IOException {
        SimProperties.Storage storage = properties.getStorage();
        Path dbPath = Paths.get(storage.getDbPath()).toAbsolutePath();
        Path parent = dbPath.getParent();
        if (parent != null) {
            Files.createDirectories(parent);
        }
        SQLiteConfig config = new SQLiteConfig();
        config.setJournalMode(SQLiteConfig.JournalMode.WAL);
        config.setBusyTimeout(storage.getBusyTimeoutMs());
        config.enforceForeignKeys(true);
        SQLiteDataSource sqliteDataSource = new SQLiteDataSource(config);
        sqliteDataSource.setUrl("jdbc:sqlite:" + dbPath);

        HikariConfig hikari = new HikariConfig();
        hikari.setDataSource(sqliteDataSource);
        hikari.setMaximumPoolSize(storage.getPoolSize());
        hikari.setPoolName("sqlite-pool");
        hikari.setConnectionTimeout(storage.getBusyTimeoutMs());
        log.info("SQLite 数据库路径: {}", dbPath);
        return new HikariDataSource(hikari);
    }
}
