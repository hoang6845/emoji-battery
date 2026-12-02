# Base activities, fragments and adapters resolve generic types at runtime.
-keepattributes Signature,InnerClasses,EnclosingMethod,*Annotation*
-keep class hoang.dqm.codebase.base.** { *; }
-keep class hoang.dqm.codebase.utils.BindingReflex { *; }

# Keep concrete generic hierarchies, including intermediate app subclasses.
-keep class * extends hoang.dqm.codebase.base.activity.BaseActivity { *; }
-keep class * extends hoang.dqm.codebase.base.activity.BaseFragment { *; }
-keep class * extends hoang.dqm.codebase.base.activity.BaseBottomSheetFragment { *; }
-keep class * extends hoang.dqm.codebase.base.adapter.BaseListAdapter { *; }
-keep class * extends hoang.dqm.codebase.base.adapter.BaseRecyclerViewAdapter { *; }
-keep class * extends hoang.dqm.codebase.base.adapter.BaseRecyclerViewItemAdapter { *; }
-keep class * extends hoang.dqm.codebase.base.adapter.BaseRecyclerViewItemShimmerAdapter { *; }

# ViewModelProvider constructs the class resolved from the generic signature.
-keep class * extends hoang.dqm.codebase.base.viewmodel.BaseViewModel {
    public <init>(...);
}

# BindingReflex and createBindingViewHolder invoke inflate by method name.
-keep class * implements androidx.viewbinding.ViewBinding {
    public static *** inflate(android.view.LayoutInflater);
    public static *** inflate(android.view.LayoutInflater, android.view.ViewGroup, boolean);
    public static *** bind(android.view.View);
}

# Base data models are read reflectively by Gson and passed through Bundles.
-keep class hoang.dqm.codebase.data.** { *; }
