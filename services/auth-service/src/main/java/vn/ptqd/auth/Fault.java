package vn.ptqd.auth;

class Fault extends RuntimeException {
    final int status;
    final String code;
    Fault(int status, String code, String message) { super(message); this.status=status; this.code=code; }
    static Fault unauthorized() { return new Fault(401,"INVALID_SESSION","Thông tin xác thực không hợp lệ hoặc phiên đã hết hạn."); }
    static Fault denied() { return new Fault(403,"FORBIDDEN","Bạn không có quyền thực hiện thao tác."); }
    static Fault invalid() { return new Fault(422,"INVALID_INPUT","Dữ liệu không hợp lệ."); }
    static Fault conflict() { return new Fault(409,"CONFLICT","Dữ liệu đã thay đổi hoặc tên đăng nhập đã tồn tại."); }
}
