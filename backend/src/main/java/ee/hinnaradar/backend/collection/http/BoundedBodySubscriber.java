package ee.hinnaradar.backend.collection.http;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.net.http.HttpResponse;
import java.nio.ByteBuffer;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.Flow;

final class BoundedBodySubscriber
        implements HttpResponse.BodySubscriber<byte[]> {

    private final int maximumBytes;

    private final ByteArrayOutputStream buffer =
            new ByteArrayOutputStream();

    private final CompletableFuture<byte[]> result =
            new CompletableFuture<>();

    private Flow.Subscription subscription;

    BoundedBodySubscriber(int maximumBytes) {
        if (maximumBytes <= 0) {
            throw new IllegalArgumentException(
                    "Maximum response size must be positive");
        }

        this.maximumBytes = maximumBytes;
    }

    static HttpResponse.BodyHandler<byte[]> handler(
            int maximumBytes) {

        return responseInfo -> {
            BoundedBodySubscriber subscriber =
                    new BoundedBodySubscriber(maximumBytes);

            long contentLength = responseInfo.headers()
                    .firstValueAsLong("Content-Length")
                    .orElse(-1);

            if (contentLength > maximumBytes) {
                subscriber.result.completeExceptionally(
                        new ResponseTooLargeException());
            }

            return subscriber;
        };
    }

    @Override
    public CompletionStage<byte[]> getBody() {
        return result;
    }

    @Override
    public void onSubscribe(Flow.Subscription subscription) {
        if (this.subscription != null) {
            subscription.cancel();
            return;
        }

        this.subscription = subscription;

        if (result.isDone()) {
            subscription.cancel();
            return;
        }

        subscription.request(1);
    }

    @Override
    public void onNext(List<ByteBuffer> items) {
        if (result.isDone()) {
            subscription.cancel();
            return;
        }

        for (ByteBuffer item : items) {
            int incoming = item.remaining();

            if (incoming > maximumBytes - buffer.size()) {
                result.completeExceptionally(
                        new ResponseTooLargeException());

                subscription.cancel();
                return;
            }

            byte[] bytes = new byte[incoming];
            item.get(bytes);
            buffer.writeBytes(bytes);
        }

        subscription.request(1);
    }

    @Override
    public void onError(Throwable throwable) {
        result.completeExceptionally(throwable);
    }

    @Override
    public void onComplete() {
        if (!result.isDone()) {
            result.complete(buffer.toByteArray());
        }
    }

    static final class ResponseTooLargeException
            extends IOException {

        ResponseTooLargeException() {
            super("HTTP response exceeded configured size limit");
        }
    }
}
