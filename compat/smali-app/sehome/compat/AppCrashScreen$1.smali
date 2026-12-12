.class Lsehome/compat/AppCrashScreen$1;
.super Ljava/lang/Object;
.source "AppCrashScreen.java"

# interfaces
.implements Landroid/view/View$OnClickListener;


# annotations
.annotation system Ldalvik/annotation/EnclosingMethod;
    value = Lsehome/compat/AppCrashScreen;->onCreate(Landroid/os/Bundle;)V
.end annotation

.annotation system Ldalvik/annotation/InnerClass;
    accessFlags = 0x0
    name = null
.end annotation


# instance fields
.field final synthetic this$0:Lsehome/compat/AppCrashScreen;

.field final synthetic val$text:Ljava/lang/String;


# direct methods
.method constructor <init>(Lsehome/compat/AppCrashScreen;Ljava/lang/String;)V
    .registers 3
    .annotation system Ldalvik/annotation/Signature;
        value = {
            "()V"
        }
    .end annotation

    .prologue
    .line 43
    iput-object p1, p0, Lsehome/compat/AppCrashScreen$1;->this$0:Lsehome/compat/AppCrashScreen;

    iput-object p2, p0, Lsehome/compat/AppCrashScreen$1;->val$text:Ljava/lang/String;

    invoke-direct {p0}, Ljava/lang/Object;-><init>()V

    return-void
.end method


# virtual methods
.method public onClick(Landroid/view/View;)V
    .registers 5

    .prologue
    .line 45
    new-instance v0, Landroid/content/Intent;

    const-string v1, "android.intent.action.SEND"

    invoke-direct {v0, v1}, Landroid/content/Intent;-><init>(Ljava/lang/String;)V

    .line 46
    const-string v1, "text/plain"

    invoke-virtual {v0, v1}, Landroid/content/Intent;->setType(Ljava/lang/String;)Landroid/content/Intent;

    .line 47
    const-string v1, "android.intent.extra.TEXT"

    iget-object v2, p0, Lsehome/compat/AppCrashScreen$1;->val$text:Ljava/lang/String;

    invoke-virtual {v0, v1, v2}, Landroid/content/Intent;->putExtra(Ljava/lang/String;Ljava/lang/String;)Landroid/content/Intent;

    .line 48
    iget-object v1, p0, Lsehome/compat/AppCrashScreen$1;->this$0:Lsehome/compat/AppCrashScreen;

    const-string v2, "Share crash report"

    invoke-static {v0, v2}, Landroid/content/Intent;->createChooser(Landroid/content/Intent;Ljava/lang/CharSequence;)Landroid/content/Intent;

    move-result-object v0

    invoke-virtual {v1, v0}, Lsehome/compat/AppCrashScreen;->startActivity(Landroid/content/Intent;)V

    .line 49
    return-void
.end method
