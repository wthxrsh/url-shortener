package url_shortener.repository;

import org.springframework.data.jpa.repository.JpaRepository;
import url_shortener.entity.AppUser;

import java.util.Optional;

public interface UserRepository extends JpaRepository<AppUser, Long> {

    Optional<AppUser> findByEmail(String email);

    boolean existsByEmail(String email);
}
