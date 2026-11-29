package pl.smartgate.ak52;
import org.junit.Test;
import static org.junit.Assert.*;
public class UpdatesTest{
    @Test public void numericVersions(){assertTrue(Updates.compare("0.10.0","0.2.0")>0);assertEquals(0,Updates.compare("0.2.0","0.2.0"));assertTrue(Updates.compare("0.1.9","0.2.0")<0);}
    @Test(expected=IllegalArgumentException.class) public void invalid(){Updates.compare("0.2.0-test","0.2.0");}
}
