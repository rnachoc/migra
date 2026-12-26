package snippets;

import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.WebSecurityConfigurerAdapter;

/**
 * Trap 16: security configuration through WebSecurityConfigurerAdapter.
 *
 * @author Ignacio Rodriguez Caro
 */
public class T16Security extends WebSecurityConfigurerAdapter {

    /** Every request needs a user, with HTTP Basic. */
    @Override
    protected void configure(HttpSecurity http) throws Exception {
        http.authorizeRequests().anyRequest().authenticated().and().httpBasic();
    }
}
