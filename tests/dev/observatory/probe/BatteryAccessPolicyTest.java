package dev.observatory.probe;
import java.util.Arrays;
import static dev.observatory.probe.BatteryAccessPolicy.*;
final class BatteryAccessPolicyTest {
    public static void main(String[] args){
        assert status(Boolean.TRUE)==Status.EXEMPT;
        assert status(Boolean.FALSE)==Status.OPTIMIZED;
        assert status(null)==Status.UNKNOWN;
        assert "Exempt (Android)".equals(label(Status.EXEMPT));
        assert "Not exempt".equals(label(Status.OPTIMIZED));
        assert "Unknown".equals(label(Status.UNKNOWN));
        assert requestOrder(Status.EXEMPT).length==0;
        assert Arrays.equals(requestOrder(Status.OPTIMIZED),new Route[]{Route.DIRECT_REQUEST,Route.APP_DETAILS,Route.SYSTEM_LIST});
        assert Arrays.equals(requestOrder(Status.UNKNOWN),new Route[]{Route.APP_DETAILS,Route.SYSTEM_LIST});
        assert Arrays.equals(appInfoOrder(),new Route[]{Route.APP_DETAILS,Route.SYSTEM_LIST});
        System.out.println("10 battery status, consent and OEM fallback policy checks passed");
    }
}
