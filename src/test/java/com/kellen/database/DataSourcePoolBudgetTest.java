package com.kellen.database;

import com.alibaba.druid.pool.DruidDataSource;
import com.alibaba.druid.spring.boot4.autoconfigure.DruidDataSourceAutoConfigure;
import com.baomidou.dynamic.datasource.DynamicRoutingDataSource;
import com.baomidou.dynamic.datasource.ds.ItemDataSource;
import com.baomidou.dynamic.datasource.spring.boot.autoconfigure.DynamicDataSourceAutoConfiguration;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.env.YamlPropertySourceLoader;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.core.env.PropertySource;
import org.springframework.core.io.ClassPathResource;

import javax.sql.DataSource;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 本服务 {@code application.yml} 的数据源块经 dynamic-datasource 原生配置建出 master、gray 两个 Druid 池，
 * 两个池借连接都最多等 1 秒：连接池占满时本服务先报错，不让请求在池前久等（服务间熔断设计稿“等数据库连接 1 秒”）。
 *
 * <p>读的是打进 Jar 的真实 {@code application.yml}；地址与账号本该来自 Nacos，这里用不可达的合成值。
 * 池延迟初始化，不连库；Seata 代理在构造时就要连库读元数据，只有它关掉，其余与运行时相同。</p>
 */
class DataSourcePoolBudgetTest {

    /** 不可达的合成地址；不带 connectTimeout、socketTimeout，与运行时的 URL 写法一致。 */
    private static final String UNREACHABLE = "jdbc:postgresql://127.0.0.1:1/message_pool_budget_none";

    private final ApplicationContextRunner runner = new ApplicationContextRunner()
            .withConfiguration(AutoConfigurations.of(DynamicDataSourceAutoConfiguration.class, DruidDataSourceAutoConfigure.class))
            .withInitializer(context -> context.getEnvironment().getPropertySources().addLast(applicationYaml()))
            .withPropertyValues(nacosConnection("master"))
            .withPropertyValues(nacosConnection("gray"))
            .withPropertyValues("spring.datasource.dynamic.lazy=true", "spring.datasource.dynamic.seata=false");

    @Test
    void bothPoolsWaitAtMostOneSecondForAConnection() {
        runner.run(context -> {
            assertThat(context).hasNotFailed();
            Map<String, Long> maxWaitMillis = new TreeMap<>();
            context.getBean(DynamicRoutingDataSource.class).getDataSources()
                    .forEach((name, dataSource) -> maxWaitMillis.put(name, realPool(dataSource).getMaxWait()));
            assertThat(maxWaitMillis).as("各池借连接最多等的毫秒数")
                    .containsExactlyInAnyOrderEntriesOf(Map.of("master", 1000L, "gray", 1000L));
        });
    }

    /** 打进 Jar 的 application.yml，排在测试属性之后：测试只覆盖地址、账号、延迟初始化与 Seata 代理。 */
    private static PropertySource<?> applicationYaml() {
        try {
            List<PropertySource<?>> documents = new YamlPropertySourceLoader()
                    .load("application.yml", new ClassPathResource("application.yml"));
            assertThat(documents).as("application.yml 只有一个文档").hasSize(1);
            return documents.getFirst();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /** Nacos 的 message-spring.yaml 给每个池的地址与账号；值是合成的，不连库。 */
    private static String[] nacosConnection(String pool) {
        String prefix = "spring.datasource.dynamic.datasource." + pool + ".";
        return new String[]{prefix + "url=" + UNREACHABLE, prefix + "username=fixture",
                prefix + "password=synthetic-fixture", prefix + "driver-class-name=org.postgresql.Driver"};
    }

    private static DruidDataSource realPool(DataSource dataSource) {
        assertThat(dataSource).isInstanceOf(ItemDataSource.class);
        DataSource real = ((ItemDataSource) dataSource).getRealDataSource();
        assertThat(real).isInstanceOf(DruidDataSource.class);
        return (DruidDataSource) real;
    }
}
