package pl.smartgate.ak52;
import org.junit.Test;
import static org.junit.Assert.*;
public class PairStateTest {
    @Test public void valid(){assertEquals(PairState.State.ACTIVE,PairState.classify(200,"","active"));}
    @Test public void blocked(){assertEquals(PairState.State.BLOCKED,PairState.classify(200,"","blocked"));}
    @Test public void deleted(){assertEquals(PairState.State.INVALID,PairState.classify(403,"pairing_invalid",""));}
    @Test public void proxy403(){assertEquals(PairState.State.OFFLINE,PairState.classify(403,"",""));}
    @Test public void unavailable(){assertEquals(PairState.State.OFFLINE,PairState.classify(503,"not_ready",""));}
    @Test public void oldServer(){assertEquals(PairState.State.UPDATE_REQUIRED,PairState.classify(404,"",""));}
}
