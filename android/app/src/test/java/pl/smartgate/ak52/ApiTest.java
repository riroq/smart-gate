package pl.smartgate.ak52;
import org.junit.Test;
import static org.junit.Assert.*;
public class ApiTest {
    @Test public void acceptsHttps() throws Exception {assertEquals("https://example.org:8443",Api.base(" https://example.org:8443/ "));}
    @Test public void rejectsUnsafeEndpoints() {
        String[] values={"http://example.org","https://user@example.org","https://example.org/extra","https://example.org/?q=x","https://example.org/#x","https://example.org:0"};
        for(String value:values){try{Api.base(value);fail("Accepted invalid endpoint: "+value);}catch(Exception expected){}}
    }
}
