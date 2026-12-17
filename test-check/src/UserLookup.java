package testcheck;

import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.Statement;

// 공개 전환 뒤 Actions 동작 확인용 (머지 금지)
public class UserLookup {
    public ResultSet find(Connection conn, String name) throws Exception {
        Statement st = conn.createStatement();
        return st.executeQuery("SELECT * FROM users WHERE name = '" + name + "'");
    }
}
