package ee.hinnaradar.backend.collection;

public class CollectionOwnershipException
        extends IllegalStateException {

    public CollectionOwnershipException(String message) {
        super(message);
    }
}
