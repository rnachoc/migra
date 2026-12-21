package snippets;

import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestMethod;
import org.springframework.web.bind.annotation.RestController;

/** Traps 4 and 5: the same controller code on Spring 4.3 and Spring 7.1. */
@RestController
public class T04OrdersController {

    @RequestMapping(value = "/orders", method = RequestMethod.GET)
    public String list() {
        return "orders";
    }
}
