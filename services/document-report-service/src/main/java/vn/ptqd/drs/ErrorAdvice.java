package vn.ptqd.drs;
import jakarta.servlet.*;
import jakarta.servlet.http.*;
import org.springframework.web.filter.OncePerRequestFilter;
import org.springframework.stereotype.Component;
import org.springframework.http.*;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.client.*;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.bind.ServletRequestBindingException;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.multipart.MaxUploadSizeExceededException;
import org.springframework.web.multipart.support.MissingServletRequestPartException;
import org.springframework.http.converter.HttpMessageNotReadableException;
import java.util.*;
import java.io.IOException;

@Component
class Correlation extends OncePerRequestFilter {
    protected void doFilterInternal(HttpServletRequest req,HttpServletResponse res,FilterChain chain)throws IOException,ServletException {
        String id=req.getHeader("X-Request-Id");
        if(id==null || !id.matches("[A-Za-z0-9._-]{1,80}")) id=UUID.randomUUID().toString();
        req.setAttribute("requestId",id);
        res.setHeader("X-Request-Id",id);
        chain.doFilter(req,res);
    }
}
@RestControllerAdvice
class ErrorAdvice {
    @ExceptionHandler({ResponseStatusException.class,RestClientException.class})
    ResponseEntity<?> error(Exception e,HttpServletRequest req) {
        int status=503;
        String message="Dịch vụ liên quan chưa sẵn sàng";
        if(e instanceof ResponseStatusException ex){status=ex.getStatusCode().value();message=Objects.requireNonNullElse(ex.getReason(),"Yêu cầu không thành công");}
        else if(e instanceof HttpClientErrorException ex){
            status=ex.getStatusCode().value();
            message=switch(status){
                case 401 -> "Phiên đăng nhập không hợp lệ hoặc đã hết hạn.";
                case 403 -> "Bạn không có quyền nhập tài liệu vào dự án này.";
                case 404 -> "Không tìm thấy dự án hoặc bạn chưa là thành viên của dự án này.";
                default -> "Yêu cầu bị từ chối";
            };
        }
        return response(status,message,req);
    }
    @ExceptionHandler({ServletRequestBindingException.class,MethodArgumentTypeMismatchException.class,
            HttpMessageNotReadableException.class,MissingServletRequestPartException.class})
    ResponseEntity<?> badRequest(HttpServletRequest req){return response(400,"Kiểm tra dữ liệu yêu cầu",req);}
    @ExceptionHandler(MaxUploadSizeExceededException.class)
    ResponseEntity<?> tooLarge(HttpServletRequest req){return response(413,"Kích thước tệp vượt giới hạn",req);}
    private ResponseEntity<?> response(int status,String message,HttpServletRequest req){
        return ResponseEntity.status(status).body(Map.of("code","DRS_"+status,"message",message,"fieldErrors",Map.of(),
            "requestId",Objects.toString(req.getAttribute("requestId"),"unknown")));
    }
}
