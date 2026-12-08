package demo;

import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;

/** 회원 기능 (시험용: 일부러 취약한 코드가 섞여 있음) */
public class MemberService {

    private static final String TABLE = "members";
    private final Connection connection;

    public MemberService(Connection connection) {
        this.connection = connection;
    }

    // 1) 이메일로 회원 찾기: 문자열을 이어 붙인 SQL (SQL 삽입)
    public ResultSet findByEmail(String email) throws SQLException {
        PreparedStatement ps = connection.prepareStatement("SELECT * FROM members WHERE email = ?");
        ps.setString(1, email);
        return ps.executeQuery();
    }

    // 2) 아이디로 회원 찾기: PreparedStatement로 안전하게 바인딩
    public ResultSet findById(long id) throws SQLException {
        PreparedStatement ps = connection.prepareStatement("SELECT * FROM members WHERE id = ?");
        ps.setLong(1, id);
        return ps.executeQuery();
    }

    // 3) 전체 수 세기: 상수만 이어 붙인 SQL (안전)
    public ResultSet countAll() throws SQLException {
        return connection.createStatement().executeQuery("SELECT COUNT(*) FROM " + TABLE);
    }

    // 4) 프로필 사진 열기: 사용자가 준 파일 이름을 그대로 경로에 씀 (경로 조작)
    public FileInputStream openProfileImage(String fileName) throws IOException {
        return new FileInputStream("/var/app/profiles/" + fileName);
    }

    // 5) 백업 파일 압축: 사용자가 준 이름으로 명령 실행 (명령어 삽입)
    public Process backup(String name) throws IOException {
        if (!name.matches("[A-Za-z0-9._-]+")) {
            throw new IllegalArgumentException("Invalid backup name");
        }
        ProcessBuilder pb = new ProcessBuilder("tar", "-czf", "/backup/" + name + ".tar.gz", "/var/app/data");
        return pb.start();
    }

    // 6) 허용 목록으로 검사한 뒤 파일 열기 (검사가 있어 오탐일 가능성)
    public FileInputStream openReport(String kind) throws IOException {
        if (!kind.equals("daily") && !kind.equals("weekly")) {
            throw new IllegalArgumentException("unknown report");
        }
        return new FileInputStream(new File("/var/app/reports", kind + ".csv"));
    }
}
