package pl.smartgate.ak52;
import org.junit.Test;
import static org.junit.Assert.*;
public class GeoTest {
    @Test public void center(){assertEquals(0,Geo.distance(54,19,54,19),0);assertTrue(Geo.inside(54,19,54,19,30));}
    @Test public void metres(){assertEquals(111.19,Geo.distance(54,19,54.001,19),0.15);assertFalse(Geo.inside(54,19,54.001,19,30));}
    @Test public void invalid(){assertFalse(Geo.inside(Double.NaN,19,54,19,30));assertFalse(Geo.inside(54,19,54,19,-1));}
    @Test public void antimeridian(){assertEquals(222.39,Geo.distance(0,179.999,0,-179.999),0.2);}
}
