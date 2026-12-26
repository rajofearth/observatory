package dev.observatory.probe;
final class SyncRetryPolicyTest {
    public static void main(String[] args){
        assert SyncRetryPolicy.rejectReport(400);assert SyncRetryPolicy.rejectReport(413);assert !SyncRetryPolicy.rejectReport(429);
        for(int code:new int[]{401,403,404,405})assert !SyncRetryPolicy.shouldRetry(code);
        for(int code:new int[]{408,429,500,503})assert SyncRetryPolicy.shouldRetry(code);
        assert SyncRetryPolicy.shouldSchedule(true,true,1);assert !SyncRetryPolicy.shouldSchedule(false,true,1);assert !SyncRetryPolicy.shouldSchedule(true,false,1);assert !SyncRetryPolicy.shouldSchedule(true,true,0);
        System.out.println("15 retry policy recovery/backoff guard checks passed");
    }
}
