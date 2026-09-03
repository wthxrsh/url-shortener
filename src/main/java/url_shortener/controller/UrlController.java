package url_shortener.controller;

import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.web.bind.annotation.*;
import url_shortener.dto.CreateUrlRequest;
import url_shortener.entity.AppUser;
import url_shortener.entity.Url;
import url_shortener.service.UserService;
import url_shortener.service.UrlService;

@RestController
@RequestMapping("/api/urls")
public class UrlController {

    private final UrlService urlService;
    private final UserService userService;

    public UrlController(UrlService urlService, UserService userService) {
        this.urlService = urlService;
        this.userService = userService;
    }

    @PostMapping
    public ResponseEntity<Url> createShortUrl(
            @Valid @RequestBody CreateUrlRequest request,
            @AuthenticationPrincipal UserDetails userDetails) {

        AppUser user = userService.getByEmail(userDetails.getUsername());

        Url url = urlService.createShortUrl(
                request.getOriginalUrl(),
                request.getExpiresAt(),
                user
        );

        return ResponseEntity
                .status(HttpStatus.CREATED)
                .body(url);
    }
    @GetMapping("/{shortCode}/stats")
    public ResponseEntity<Url> getStatistics(
            @PathVariable String shortCode,
            @AuthenticationPrincipal UserDetails userDetails) {

        AppUser user = userService.getByEmail(userDetails.getUsername());

        return ResponseEntity.ok(
                urlService.getStatistics(shortCode, user)
        );
    }
}
