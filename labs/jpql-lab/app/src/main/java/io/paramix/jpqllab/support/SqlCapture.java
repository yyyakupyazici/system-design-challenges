package io.paramix.jpqllab.support;

import org.hibernate.resource.jdbc.spi.StatementInspector;

import java.util.ArrayList;
import java.util.List;

/**
 * Hibernate'in veritabanına gönderdiği her SQL'i yakalar (thread başına).
 * application.yml'de hibernate.session_factory.statement_inspector ile kayıtlı.
 * Testler "kaç sorgu atıldı / üretilen SQL ne" sorusunu bununla cevaplıyor,
 * playground uç noktası da üretilen SQL'i bununla gösteriyor.
 */
public class SqlCapture implements StatementInspector {

    private static final ThreadLocal<List<String>> STATEMENTS = ThreadLocal.withInitial(ArrayList::new);

    @Override
    public String inspect(String sql) {
        STATEMENTS.get().add(sql);
        return sql;
    }

    public static void clear() {
        STATEMENTS.get().clear();
    }

    public static List<String> statements() {
        return List.copyOf(STATEMENTS.get());
    }

    public static List<String> selects() {
        return STATEMENTS.get().stream().filter(s -> s.stripLeading().toLowerCase().startsWith("select")).toList();
    }

    public static int count() {
        return STATEMENTS.get().size();
    }

    public static String last() {
        List<String> list = STATEMENTS.get();
        return list.isEmpty() ? null : list.get(list.size() - 1);
    }
}
