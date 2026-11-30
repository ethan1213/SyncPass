package cl.duoc.syncpass.notificacion;
import java.util.List;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;
import org.springframework.http.HttpStatus;

@RestController
@RequestMapping("/api/notificaciones")
public class NotificacionController {
    private final NotificacionService service;
    public NotificacionController(NotificacionService service) { this.service=service; }
    @GetMapping public List<NotificacionService.Aviso> listar(@AuthenticationPrincipal Jwt jwt) { return service.listar(jwt.getSubject()); }
    @PutMapping("/{id}/leida") @ResponseStatus(HttpStatus.NO_CONTENT)
    public void leer(@PathVariable String id,@AuthenticationPrincipal Jwt jwt) { service.leer(jwt.getSubject(),id); }
}
