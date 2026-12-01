plugins {
    id("com.android.asset-pack")
}

assetPack {
    packName.set("pose_model")
    dynamicDelivery {
        deliveryType.set("install-time")
    }
}
